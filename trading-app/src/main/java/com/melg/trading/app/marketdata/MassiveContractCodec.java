package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_METADATA_UNKNOWN;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_RESPONSE_INVALID;

import com.melg.trading.core.marketdata.AcquisitionException;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Validates Massive futures contract records and maps them to the platform metadata shape. */
final class MassiveContractCodec {
  private static final Map<String, BigDecimal> MULTIPLIERS =
      Map.ofEntries(
          Map.entry("MNQ", new BigDecimal("2")),
          Map.entry("NQ", new BigDecimal("20")),
          Map.entry("MES", new BigDecimal("5")),
          Map.entry("ES", new BigDecimal("50")),
          Map.entry("MYM", new BigDecimal("0.5")),
          Map.entry("YM", new BigDecimal("5")),
          Map.entry("MGC", new BigDecimal("10")),
          Map.entry("GC", new BigDecimal("100")),
          Map.entry("RTY", new BigDecimal("50")),
          Map.entry("M2K", new BigDecimal("5")));

  private MassiveContractCodec() {}

  static MassiveContract resolve(
      JsonNode envelope, String productCode, String ticker, LocalDate asOfDate) {
    return resolveResults(results(envelope, 1000), productCode, ticker, asOfDate);
  }

  static MassiveContract resolveResults(
      JsonNode results, String productCode, String ticker, LocalDate asOfDate) {
    JsonNode match = null;
    for (JsonNode result : results) {
      if (ticker.equals(optionalText(result, "ticker"))) {
        if (match != null) throw metadata("Ambiguous contract metadata");
        match = result;
      }
    }
    if (match == null) throw metadata("Contract metadata missing");
    String responseTicker = text(match, "ticker");
    String responseProduct = text(match, "product_code");
    if (!responseTicker.equals(ticker) || !responseProduct.equals(productCode)) {
      throw metadata("Contract metadata does not match the requested product and ticker");
    }
    PolicyFacts facts = validatePolicy(match, productCode, asOfDate);
    String groupCode = optionalText(match, "group_code");
    if (groupCode == null) groupCode = productCode;
    String contractId =
        productCode + "|" + facts.venue() + "|" + ticker + "|" + facts.settlementDate();
    return new MassiveContract(
        productCode,
        productCode,
        groupCode,
        ticker,
        facts.venue(),
        contractId,
        facts.tickSize(),
        facts.multiplier(),
        facts.currency(),
        facts.firstTradeDate(),
        facts.lastTradeDate(),
        facts.settlementDate(),
        asOfDate,
        true,
        facts.tradeDates());
  }

  static ObjectNode canonicalContract(String root, JsonNode result, LocalDate asOfDate) {
    if (!root.equals(text(result, "product_code"))) {
      throw metadata("Contract metadata does not match the requested product");
    }
    if (isSpread(result)) {
      ObjectNode spread = JsonNodeFactory.instance.objectNode();
      spread.put("root", root);
      spread.put("spread", true);
      return spread;
    }
    PolicyFacts facts = validatePolicy(result, root, asOfDate);
    ObjectNode contract = JsonNodeFactory.instance.objectNode();
    contract.put("root", root);
    contract.put("venue", facts.venue());
    contract.put("ticker", facts.ticker());
    contract.put(
        "contractId",
        root + "|" + facts.venue() + "|" + facts.ticker() + "|" + facts.settlementDate());
    contract.put("expiry", facts.settlementDate().toString());
    contract.put("tickSize", facts.tickSize().toPlainString());
    contract.put("currency", facts.currency().toUpperCase(Locale.ROOT));
    contract.put("multiplier", facts.multiplier().toPlainString());
    contract.put("spread", false);
    ArrayNode dates = contract.putArray("tradeDates");
    for (LocalDate date : facts.tradeDates()) dates.add(date.toString());
    return contract;
  }

  private static PolicyFacts validatePolicy(JsonNode node, String productCode, LocalDate asOfDate) {
    if (isSpread(node)) throw metadata("Spread or combination contract is not an outright");
    String ticker = text(node, "ticker");
    String venue = text(node, "trading_venue");
    BigDecimal tickSize = positiveDecimal(node, "trade_tick_size");
    String currency = optionalText(node, "currency");
    if (currency == null) currency = "USD";
    if (!currency.equalsIgnoreCase("USD")) throw metadata("Unsupported contract currency");
    LocalDate first = date(node, "first_trade_date");
    LocalDate last = date(node, "last_trade_date");
    LocalDate settlement = optionalDate(node, "settlement_date");
    if (settlement == null) settlement = last;
    if (first.isAfter(last) || last.isAfter(settlement)) {
      throw metadata("Contract dates are inconsistent");
    }
    BigDecimal multiplier = optionalPositiveDecimal(node, "multiplier");
    if (multiplier == null) multiplier = optionalPositiveDecimal(node, "contract_multiplier");
    if (multiplier == null) multiplier = MULTIPLIERS.get(productCode.toUpperCase(Locale.ROOT));
    if (multiplier == null) throw metadata("Unknown contract multiplier");
    boolean active =
        node.has("active")
            ? booleanValue(node, "active")
            : !asOfDate.isBefore(first) && !asOfDate.isAfter(last);
    if (!active || asOfDate.isBefore(first) || asOfDate.isAfter(last)) {
      throw metadata("Contract is not active on the as-of date");
    }
    return new PolicyFacts(
        ticker,
        venue,
        tickSize,
        multiplier,
        currency,
        first,
        last,
        settlement,
        tradeDates(node, first, last));
  }

  private record PolicyFacts(
      String ticker,
      String venue,
      BigDecimal tickSize,
      BigDecimal multiplier,
      String currency,
      LocalDate firstTradeDate,
      LocalDate lastTradeDate,
      LocalDate settlementDate,
      List<LocalDate> tradeDates) {}

  static void requireTpM1Facts(MassiveContract contract, JsonNode products) {
    JsonNode outright = null;
    for (JsonNode row : products) {
      if (!"MNQ".equals(text(row, "product_code")) || !"single".equals(text(row, "type"))) {
        continue;
      }
      if (outright != null) throw metadata("Ambiguous MNQ product metadata");
      outright = row;
    }
    if (outright == null
        || !"XCME".equals(text(outright, "trading_venue"))
        || !"USD".equals(text(outright, "trade_currency_code"))
        || !"IPNT".equals(text(outright, "unit_of_measure"))
        || positiveDecimal(outright, "unit_of_measure_qty").compareTo(BigDecimal.valueOf(2)) != 0
        || !"XCME".equals(contract.venue())
        || !"USD".equals(contract.currency())
        || contract.multiplier().compareTo(BigDecimal.valueOf(2)) != 0
        || contract.tickSize().compareTo(new BigDecimal("0.25")) != 0
        || !contract.firstTradeDate().equals(LocalDate.parse("2025-09-19"))
        || !contract.lastTradeDate().equals(LocalDate.parse("2026-12-18"))
        || !contract.settlementDate().equals(contract.lastTradeDate())) {
      throw metadata("MNQZ6 metadata does not match the approved contract");
    }
  }

  static JsonNode results(JsonNode envelope, int maxRows) {
    if (!envelope.isObject()
        || envelope.has("error")
        || !envelope.path("results").isArray()
        || envelope.path("results").size() > maxRows) {
      throw invalid();
    }
    JsonNode status = envelope.path("status");
    if (!status.isMissingNode()
        && (!status.isString() || !status.asText().equalsIgnoreCase("OK"))) {
      throw invalid();
    }
    return envelope.path("results");
  }

  private static List<LocalDate> tradeDates(JsonNode result, LocalDate first, LocalDate last) {
    JsonNode array =
        result.has("trade_dates") ? result.path("trade_dates") : result.path("tradeDates");
    Set<LocalDate> dates = new LinkedHashSet<>();
    if (array.isArray()) {
      for (JsonNode node : array) {
        LocalDate parsed = parseDate(node, "trade_dates");
        if (parsed.isBefore(first) || parsed.isAfter(last)) {
          throw metadata("Trade dates do not match first/last trade dates");
        }
        dates.add(parsed);
      }
    } else if (array.isMissingNode()) {
      dates.add(first);
      dates.add(last);
    } else {
      throw metadata("Invalid trade_dates field");
    }
    if (dates.isEmpty()) throw metadata("Missing trade dates");
    List<LocalDate> sorted = new ArrayList<>(dates);
    sorted.sort(LocalDate::compareTo);
    return List.copyOf(sorted);
  }

  private static boolean isSpread(JsonNode node) {
    if (node.has("spread") && node.path("spread").isBoolean() && node.path("spread").asBoolean()) {
      return true;
    }
    String type = optionalText(node, "type");
    if (type == null) type = optionalText(node, "contract_type");
    if (type == null) type = optionalText(node, "product_type");
    if (type == null) return false;
    String normalized = type.toLowerCase(Locale.ROOT);
    return normalized.contains("spread")
        || normalized.contains("combo")
        || normalized.contains("combination");
  }

  private static BigDecimal positiveDecimal(JsonNode node, String field) {
    BigDecimal value = decimal(node, field);
    if (value.signum() <= 0) throw metadata("Invalid decimal field: " + field);
    return value;
  }

  private static BigDecimal optionalPositiveDecimal(JsonNode node, String field) {
    if (!node.has(field) || node.path(field).isNull()) return null;
    return positiveDecimal(node, field);
  }

  private static BigDecimal decimal(JsonNode node, String field) {
    JsonNode value = node.path(field);
    try {
      BigDecimal parsed;
      if (value.isString()) {
        parsed = new BigDecimal(value.asText());
      } else if (value.isNumber()) {
        parsed = value.decimalValue();
      } else {
        throw metadata("Missing or invalid decimal field: " + field);
      }
      if (parsed.signum() < 0) throw metadata("Negative decimal field: " + field);
      return parsed.scale() < 0 ? parsed.setScale(0) : parsed;
    } catch (NumberFormatException | ArithmeticException e) {
      throw metadata("Invalid decimal field: " + field);
    }
  }

  private static LocalDate date(JsonNode node, String field) {
    JsonNode value = node.path(field);
    return parseDate(value, field);
  }

  private static LocalDate optionalDate(JsonNode node, String field) {
    if (!node.has(field) || node.path(field).isNull()) return null;
    return date(node, field);
  }

  private static LocalDate parseDate(JsonNode value, String field) {
    if (!value.isString()) throw metadata("Invalid date field: " + field);
    try {
      return LocalDate.parse(value.asText());
    } catch (DateTimeException e) {
      throw metadata("Invalid date field: " + field);
    }
  }

  private static boolean booleanValue(JsonNode node, String field) {
    JsonNode value = node.path(field);
    if (!value.isBoolean()) throw metadata("Invalid boolean field: " + field);
    return value.asBoolean();
  }

  private static String text(JsonNode node, String field) {
    String value = optionalText(node, field);
    if (value == null) throw metadata("Missing or invalid field: " + field);
    return value;
  }

  private static String optionalText(JsonNode node, String field) {
    JsonNode value = node.path(field);
    if (value.isMissingNode() || value.isNull()) return null;
    if (!value.isString() || value.asText().isBlank()) {
      throw metadata("Invalid field: " + field);
    }
    return value.asText();
  }

  private static AcquisitionException metadata(String reason) {
    return new AcquisitionException(MD_METADATA_UNKNOWN, reason);
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(
        MD_RESPONSE_INVALID, "Invalid provider response or continuation");
  }
}
