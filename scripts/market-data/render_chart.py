#!/usr/bin/env python3
"""Render fetched bar JSONL (fetch_massive_aggs.py output) into a self-contained
candlestick HTML chart with optional 3-candle fair-value-gap overlays, and
optionally screenshot it to PNG via headless Chrome for terminal display.

Stdlib only. Price-only by operator preference; timestamps render in
America/New_York (ADR-0002). Writes only the files you ask for.
"""

from __future__ import annotations

import argparse
import html
import json
import math
import shutil
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

ET = ZoneInfo("America/New_York")
BULL, BEAR, ACC = "#166534", "#be123c", "#1d4ed8"
CHROME_CANDIDATES = ("google-chrome-stable", "google-chrome", "chromium", "chromium-browser")
REQUIRED_FIELDS = ("window_start", "open", "high", "low", "close")

# chart geometry
H = 500
ML, MR, MT, MB = 64, 20, 28, 46


def load_bars(path):
    bars = []
    text = Path(path).read_text(encoding="utf-8")
    for ln, line in enumerate(text.splitlines(), 1):
        line = line.strip()
        if not line:
            continue
        try:
            bar = json.loads(line)
        except json.JSONDecodeError as exc:
            raise ValueError(f"{path}:{ln}: invalid JSON ({exc})") from exc
        missing = [k for k in REQUIRED_FIELDS if k not in bar]
        if missing:
            raise ValueError(f"{path}:{ln}: missing fields {missing}")
        bars.append(bar)
    if not bars:
        raise ValueError(f"{path}: no bars")
    bars.sort(key=lambda b: b["window_start"])
    return bars


def infer_interval(bars):
    if len(bars) < 2:
        return "daily"
    gaps = sorted(bars[i + 1]["window_start"] - bars[i]["window_start"]
                  for i in range(len(bars) - 1))
    return "intraday" if gaps[len(gaps) // 2] < 6 * 3600 * 1_000_000_000 else "daily"


def compute_fvg(bars):
    """Strict 3-candle fair value gaps with fill state.

    bull: candle-3 low > candle-1 high, zone [c1.high, c3.low]
    bear: candle-3 high < candle-1 low, zone [c3.high, c1.low]
    FILLED = a later bar traded fully through; PARTIAL = entered but not through;
    UNFILLED = never re-entered (live).
    """
    fvgs = []
    for i in range(2, len(bars)):
        c1, c3 = bars[i - 2], bars[i]
        if c3["low"] > c1["high"]:
            fvgs.append({"kind": "bull", "i": i, "lo": c1["high"], "hi": c3["low"]})
        if c3["high"] < c1["low"]:
            fvgs.append({"kind": "bear", "i": i, "lo": c3["high"], "hi": c1["low"]})
    for f in fvgs:
        state, fill_i = "UNFILLED", None
        for j in range(f["i"] + 1, len(bars)):
            b = bars[j]
            if f["kind"] == "bull":
                if b["low"] <= f["lo"]:
                    state, fill_i = "FILLED", j
                    break
                if b["low"] < f["hi"] and state != "PARTIAL":
                    state, fill_i = "PARTIAL", j
            else:
                if b["high"] >= f["hi"]:
                    state, fill_i = "FILLED", j
                    break
                if b["high"] > f["lo"] and state != "PARTIAL":
                    state, fill_i = "PARTIAL", j
        f["state"], f["fill_i"], f["size"] = state, fill_i, f["hi"] - f["lo"]
    return fvgs


def chart_width(n):
    return min(1600, max(640, ML + MR + n * 24))


def _bar_dt(bar):
    return datetime.fromtimestamp(bar["window_start"] / 1e9, tz=timezone.utc)


def _axis_labels(bars, interval):
    if interval == "daily":
        out = []
        for b in bars:
            sed = b.get("session_end_date")
            out.append(sed[5:] if sed else _bar_dt(b).astimezone(ET).strftime("%m-%d"))
        return out
    ets = [_bar_dt(b).astimezone(ET) for b in bars]
    if len({d.date() for d in ets}) > 1:
        return [d.strftime("%m-%d %H:%M") for d in ets]
    return [d.strftime("%H:%M") for d in ets]


def _full_dates(bars, interval):
    if interval == "daily":
        seds = [b.get("session_end_date") for b in bars]
        if all(seds):
            return seds[0], seds[-1]
    ets = [_bar_dt(b).astimezone(ET).date().isoformat() for b in bars]
    return ets[0], ets[-1]


def _tick_step(span):
    base = 10 ** math.floor(math.log10(span / 5))
    for m in (1, 2, 5, 10):
        if span / (m * base) <= 8:
            return m * base
    return 10 * base


CSS = """
<style>
  .mnp-wrap{font-family:ui-sans-serif,system-ui,-apple-system,'Segoe UI',Roboto,sans-serif;color:#0f172a;background:#f8fafc;padding:24px 16px;max-width:1160px;margin:0 auto}
  .mnp-wrap h1{font-size:20px;line-height:1.3;margin:0 0 4px}
  .mnp-sub{font-size:13px;color:#475569;margin:0 0 4px}
  .mnp-facts{font-size:13px;color:#334155;margin:0 0 14px}
  .mnp-facts b{color:#0f172a}
  .mnp-card{background:#fff;border:1px solid #e2e8f0;border-radius:10px;padding:12px;position:relative;overflow-x:auto}
  .mnp-legend{font-size:12px;color:#475569;margin:10px 2px 0}
  .mnp-tip{position:absolute;display:none;pointer-events:none;background:#0f172a;color:#f8fafc;font-size:12px;line-height:1.5;padding:8px 10px;border-radius:6px;white-space:nowrap;z-index:10}
  .mnp-tip .n{color:#fbbf24}
  table.mnp-t{border-collapse:collapse;width:100%;font-size:12.5px;margin-top:18px}
  table.mnp-t th{text-align:left;color:#475569;font-weight:600;border-bottom:2px solid #e2e8f0;padding:5px 8px}
  table.mnp-t td{border-bottom:1px solid #eef2f7;padding:5px 8px;font-variant-numeric:tabular-nums}
  table.mnp-t tr.live td{background:#fff7ed}
  .mnp-foot{font-size:12px;color:#64748b;margin-top:16px;line-height:1.6}
  .mnp-h2{font-size:15px;margin:22px 0 6px}
</style>
"""

JS = """
<script>
(function(){
  var DATA = __DATA__;
  var wrap = document.currentScript.parentNode;
  var tip = wrap.querySelector('.mnp-tip');
  var hits = wrap.querySelectorAll('.hit');
  function fmt(p){return p.toLocaleString('en-US',{minimumFractionDigits:2,maximumFractionDigits:2});}
  hits.forEach(function(r){
    r.addEventListener('mousemove', function(e){
      var d = DATA[+r.getAttribute('data-i')];
      var html = '<b>' + d.dow + ' ' + d.d + '</b><br>' +
        'O ' + fmt(d.o) + ' &nbsp; H ' + fmt(d.h) + '<br>' +
        'L ' + fmt(d.l) + ' &nbsp; C ' + fmt(d.c) + '<br>' +
        'range ' + fmt(d.range);
      d.notes.forEach(function(nt){ html += '<br><span class="n">' + nt + '</span>'; });
      tip.innerHTML = html;
      tip.style.display = 'block';
      var card = wrap.querySelector('.mnp-card');
      var cr = card.getBoundingClientRect();
      var x = e.clientX - cr.left + card.scrollLeft + 14;
      var y = e.clientY - cr.top + 10;
      if (x + tip.offsetWidth > cr.left + cr.width - 8) x = e.clientX - cr.left + card.scrollLeft - tip.offsetWidth - 14;
      tip.style.left = x + 'px';
      tip.style.top = y + 'px';
    });
    r.addEventListener('mouseleave', function(){ tip.style.display = 'none'; });
  });
})();
</script>
"""

HALO = ' paint-order="stroke" stroke="#ffffff" stroke-width="3.5" stroke-linejoin="round"'


def build_html(bars, title=None, fvg=True, max_table_rows=25):
    n = len(bars)
    if n == 0:
        raise ValueError("no bars")
    interval = infer_interval(bars)
    labels = _axis_labels(bars, interval)
    fvgs = compute_fvg(bars) if fvg else []
    live = [f for f in fvgs if f["state"] == "UNFILLED"]
    formation = {}
    for f in fvgs:
        formation.setdefault(f["i"], []).append(f)

    pmin = min(b["low"] for b in bars)
    pmax = max(b["high"] for b in bars)
    pad = (pmax - pmin) * 0.04
    dlo, dhi = pmin - pad, pmax + pad
    W = chart_width(n)
    slot = (W - ML - MR) / n
    bw = slot * 0.62
    ph = H - MT - MB

    def X(i):
        return ML + i * slot + slot / 2

    def Y(p):
        return MT + (dhi - p) * (ph / (dhi - dlo))

    def fmt(p):
        return f"{p:,.2f}"

    formed_label = lambda f: (labels[f["i"]] if interval == "daily"
                              else _bar_dt(bars[f["i"]]).astimezone(ET).strftime("%H:%M"))

    s = [f'<svg viewBox="0 0 {W} {H}" role="img" '
         f'aria-label="{"candlestick chart with fair value gaps" if fvg else "candlestick chart"}" '
         f'style="width:100%;height:auto;display:block">']

    step = _tick_step(dhi - dlo)
    tick_fmt = (lambda t: f"{t:,.0f}") if step >= 1 else (lambda t: f"{t:,.2f}")
    t = math.ceil(dlo / step) * step
    while t < dhi:
        y = Y(t)
        s.append(f'<line x1="{ML}" y1="{y:.1f}" x2="{W - MR}" y2="{y:.1f}" stroke="#e2e8f0" stroke-width="1"/>')
        s.append(f'<text x="{ML - 8}" y="{y + 4:.1f}" text-anchor="end" font-size="11" fill="#475569">{tick_fmt(t)}</text>')
        t += step

    for f in live:
        bear = f["kind"] == "bear"
        color = BEAR if bear else BULL
        tint = "rgba(190,18,60,0.08)" if bear else "rgba(22,101,52,0.08)"
        x0 = X(f["i"]) - slot / 2
        y0, y1 = Y(f["hi"]), Y(f["lo"])
        s.append(f'<rect x="{x0:.1f}" y="{y0:.1f}" width="{W - MR - x0:.1f}" height="{y1 - y0:.1f}" fill="{tint}"/>')
        for ye in (y0, y1):
            s.append(f'<line x1="{x0:.1f}" y1="{ye:.1f}" x2="{W - MR}" y2="{ye:.1f}" stroke="{color}" stroke-width="1" stroke-dasharray="4 3" opacity="0.45"/>')

    lc = bars[-1]["close"]
    s.append(f'<line x1="{ML}" y1="{Y(lc):.1f}" x2="{W - MR}" y2="{Y(lc):.1f}" stroke="{ACC}" stroke-width="1.5" stroke-dasharray="6 4"/>')
    s.append(f'<text x="{ML + 6}" y="{Y(lc) - 6:.1f}" font-size="11" font-weight="600" fill="{ACC}"{HALO}>last close {fmt(lc)} \u00b7 {labels[-1]}</text>')

    for i, b in enumerate(bars):
        bull = b["close"] >= b["open"]
        col = BULL if bull else BEAR
        x = X(i)
        s.append(f'<line x1="{x:.1f}" y1="{Y(b["high"]):.1f}" x2="{x:.1f}" y2="{Y(b["low"]):.1f}" stroke="{col}" stroke-width="1.6"/>')
        yo, yc = Y(b["open"]), Y(b["close"])
        top = min(yo, yc)
        h = max(abs(yc - yo), 1.2)
        fill = "#ffffff" if bull else col
        s.append(f'<rect x="{x - bw / 2:.1f}" y="{top:.1f}" width="{bw:.1f}" height="{h:.1f}" fill="{fill}" stroke="{col}" stroke-width="1.4" rx="1"/>')

    for f in live:
        bear = f["kind"] == "bear"
        color = BEAR if bear else BULL
        y0, y1 = Y(f["hi"]), Y(f["lo"])
        lab = (f"LIVE {'bear' if bear else 'bull'} FVG {f['lo']:,.0f}\u2013{f['hi']:,.0f} "
               f"\u00b7 formed {formed_label(f)}")
        s.append(f'<text x="{W - MR - 6}" y="{(y0 + y1) / 2 + 4:.1f}" text-anchor="end" font-size="12" '
                 f'font-weight="600" fill="{color}"{HALO}>{lab}</text>')

    if fvg:
        for f in fvgs:
            x = X(f["i"])
            y = H - MB - 10
            col = BEAR if f["kind"] == "bear" else BULL
            if f["kind"] == "bull":
                s.append(f'<path d="M {x:.1f} {y - 5:.1f} L {x - 5:.1f} {y + 3:.1f} L {x + 5:.1f} {y + 3:.1f} Z" fill="{col}" opacity="0.85"/>')
            else:
                s.append(f'<path d="M {x:.1f} {y + 3:.1f} L {x - 5:.1f} {y - 5:.1f} L {x + 5:.1f} {y - 5:.1f} Z" fill="{col}" opacity="0.85"/>')

    axis_step = max(1, math.ceil(n / 8))
    for i in range(0, n, axis_step):
        s.append(f'<text x="{X(i):.1f}" y="{H - MB + 18}" text-anchor="middle" font-size="11" fill="#475569">{labels[i]}</text>')

    for i in range(n):
        s.append(f'<rect class="hit" x="{X(i) - slot / 2:.1f}" y="{MT}" width="{slot:.1f}" height="{ph}" fill="transparent" data-i="{i}" style="cursor:crosshair"/>')
    s.append("</svg>")

    data = []
    for i, b in enumerate(bars):
        when = _bar_dt(b).astimezone(ET)
        notes = []
        if fvg:
            for f in formation.get(i, []):
                notes.append(f"{'\u25b2 bull' if f['kind'] == 'bull' else '\u25bc bear'} "
                             f"FVG formed here ({f['lo']:,.2f}\u2013{f['hi']:,.2f})")
        data.append({"d": labels[i], "dow": when.strftime("%a"),
                     "o": b["open"], "h": b["high"], "l": b["low"], "c": b["close"],
                     "range": b["high"] - b["low"], "notes": notes})

    table_html = ""
    if fvg and fvgs:
        ordered = sorted(range(len(fvgs)), key=lambda k: fvgs[k]["i"])
        if max_table_rows and len(ordered) > max_table_rows:
            keep = {k for k in ordered if fvgs[k]["state"] == "UNFILLED"}
            for k in reversed(ordered):
                if len(keep) >= max_table_rows:
                    break
                keep.add(k)
            shown = sorted(keep)
            omitted = len(ordered) - len(shown)
        else:
            shown, omitted = ordered, 0
        trs = []
        for k in shown:
            f = fvgs[k]
            fill_d = labels[f["fill_i"]] if f["fill_i"] is not None else "\u2014"
            is_live = f["state"] == "UNFILLED"
            arrow = "&#9650;" if f["kind"] == "bull" else "&#9660;"
            dircol = BULL if f["kind"] == "bull" else BEAR
            trs.append(f'<tr{" class=\"live\"" if is_live else ""}><td>{labels[f["i"]]}</td>'
                       f'<td style="color:{dircol};font-weight:600">{arrow} {f["kind"]}</td>'
                       f'<td>{f["lo"]:,.2f}</td><td>{f["hi"]:,.2f}</td><td>{f["size"]:,.2f}</td>'
                       f'<td style="font-weight:{"700" if is_live else "400"}">{f["state"]}'
                       f'{"  \u2190 LIVE" if is_live else ""}</td><td>{fill_d}</td></tr>')
        if omitted:
            trs.append(f'<tr><td colspan="7">\u2026and {omitted} older FVGs omitted '
                       f'(raise --max-table-rows)</td></tr>')
        table_html = (f'<h2 class="mnp-h2">All 3-candle fair value gaps in window ({len(fvgs)})</h2>'
                      f'<table class="mnp-t"><thead><tr><th>Formed</th><th>Dir</th><th>Zone lo</th>'
                      f'<th>Zone hi</th><th>Size (pts)</th><th>Status</th><th>Filled / touched</th>'
                      f'</tr></thead><tbody>{"".join(trs)}</tbody></table>')

    if title is None:
        ticker = bars[0].get("ticker") or "bars"
        kind = "1-day" if interval == "daily" else "intraday"
        unit = "sessions" if interval == "daily" else "bars"
        d0, d1 = _full_dates(bars, interval)
        title = f"{ticker} {kind} bars \u00b7 {d0} \u2192 {d1} \u00b7 {n} {unit}"
    hi_bar = max(bars, key=lambda b: b["high"])
    lo_bar = min(bars, key=lambda b: b["low"])
    hi_lab = labels[bars.index(hi_bar)]
    lo_lab = labels[bars.index(lo_bar)]
    net = bars[-1]["close"] - bars[0]["open"]

    legend = ("hollow green = up session &middot; filled rose = down session"
              + (" &middot; shaded bands = <b>unfilled (live) FVG zones</b>"
                 " &middot; &#9650;/&#9660; = FVG formation bar" if fvg else "")
              + " &middot; dashed blue = last close &middot; hover a bar for OHLC")
    foot = ("Method: strict 3-candle FVG &mdash; bullish when candle-3 low &gt; candle-1 high "
            "(zone between them), bearish when candle-3 high &lt; candle-1 low; FILLED = a later bar "
            "traded fully through the zone, PARTIAL = entered but not through, UNFILLED = never "
            "re-entered (live).<br>" if fvg else "") + (
            "Timestamps rendered in America/New_York. The provider payload stays gitignored; "
            "rendering writes only the files you requested.")

    body = f"""
<div class="mnp-wrap">
  <h1>{html.escape(title)}</h1>
  <p class="mnp-sub">{html.escape(bars[0].get("ticker") or "")} &middot; {interval} bars &middot;
  {html.escape(_full_dates(bars, interval)[0])} &rarr; {html.escape(_full_dates(bars, interval)[1])}
  &middot; {n} {"sessions" if interval == "daily" else "bars"} &middot; USD index points &middot; price-only</p>
  <p class="mnp-facts">window high <b>{fmt(hi_bar['high'])}</b> ({hi_lab}) &middot; window low
  <b>{fmt(lo_bar['low'])}</b> ({lo_lab}) &middot; open&rarr;close net <b>{net:+,.2f}</b> &middot;
  last close <b>{fmt(lc)}</b> ({labels[-1]})</p>
  <div class="mnp-card">
    {''.join(s)}
    <div class="mnp-tip"></div>
    {JS.replace('__DATA__', json.dumps(data))}
  </div>
  <p class="mnp-legend">{legend}</p>
  {table_html}
  <p class="mnp-foot">{foot}</p>
</div>
"""
    return CSS + body


def find_chrome():
    for name in CHROME_CANDIDATES:
        found = shutil.which(name)
        if found:
            return found
    return None


def screenshot_png(html_path, png_path, window=(1180, 1500), scale=2):
    chrome = find_chrome()
    if chrome is None:
        return False
    cmd = [chrome, "--headless=new", "--disable-gpu", "--hide-scrollbars",
           f"--force-device-scale-factor={scale}",
           f"--window-size={window[0]},{window[1]}",
           f"--screenshot={png_path}", Path(html_path).resolve().as_uri()]
    result = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
    return result.returncode == 0 and Path(png_path).exists()


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--input", required=True, help="bars JSONL (fetch_massive_aggs.py output)")
    ap.add_argument("--output", help="HTML output (default: <input stem>-chart.html beside input)")
    ap.add_argument("--png", help="also render a PNG screenshot here (needs headless Chrome)")
    ap.add_argument("--window-size", help="PNG window WxH (default: computed width x 1500)")
    ap.add_argument("--title", help="chart heading (default: derived from ticker/window)")
    ap.add_argument("--max-table-rows", type=int, default=25, help="FVG table row cap (0 = no cap)")
    ap.add_argument("--no-fvg", action="store_true", help="skip fair-value-gap overlays and table")
    args = ap.parse_args(argv)

    inp = Path(args.input)
    bars = load_bars(inp)
    fvgs = compute_fvg(bars) if not args.no_fvg else []
    live = sum(1 for f in fvgs if f["state"] == "UNFILLED")
    html_text = build_html(bars, title=args.title, fvg=not args.no_fvg,
                           max_table_rows=args.max_table_rows)
    out = Path(args.output) if args.output else inp.with_name(inp.stem + "-chart.html")
    out.write_text(html_text, encoding="utf-8")
    print(f"bars={len(bars)} interval={infer_interval(bars)} fvgs={len(fvgs)} live={live}")
    print(f"html={out} bytes={len(html_text)}")

    if args.png:
        if args.window_size:
            w, h = (int(v) for v in args.window_size.lower().split("x"))
        else:
            w, h = max(1180, chart_width(len(bars)) + 80), 1500
        if screenshot_png(out, Path(args.png), (w, h)):
            print(f"png={args.png} window={w}x{h}")
        else:
            print(f"warning: PNG render failed (no headless Chrome? window={w}x{h})",
                  file=sys.stderr)
            return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())