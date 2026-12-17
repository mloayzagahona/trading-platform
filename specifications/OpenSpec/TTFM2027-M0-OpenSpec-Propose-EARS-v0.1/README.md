# M0 proposal input package v0.1

This overlay is for an existing OpenSpec repository. Extract to a staging directory, review and merge CLAUDE.md and docs. Do not overwrite existing files blindly. No openspec/changes or openspec/specs files are supplied. Initialize OpenSpec separately if needed. Keep all original trading specs and M1–M16 intact.

In Claude Code invoke the installed `openspec:propose` skill using its actual registered name (often `/opsx:propose` in current workflows). Supply this argument or prompt:

> Propose m00-project-foundation using docs/technical-specifications/M00-ProjectFoundation-EARS-v0.1.md as the authoritative input. Read CLAUDE.md, companion ADRs and traceability matrix. Generate proposal, design, delta spec and tasks only. Preserve IDs and scenarios. Resolve or flag blockers. Do not implement or archive. Stop for approval.

Then run `openspec validate m00-project-foundation --strict` from the repository root. Review generated artifacts and compare against the input and CSV. If an M0 change already exists, do not generate a duplicate; reconcile with approval. Skill names depend on installed version; inspect local skill list if unavailable.

The dependency manifest and ADRs are proposed, not verified compatibility claims. No source trading documents are bundled. No Java, POM or CI implementation is included.
