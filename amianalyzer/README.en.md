# AmiAnalyzer · Trip plots

[Français](README.md) · [Implementation plan and acceptance tests in French](SPEC.md)

Open [index.html](index.html) locally in a recent browser with gzip DecompressionStream support. On GitHub, use **Download raw file** first. Drop one trusted AmiDiag TAR archive onto the page. No installation, upload or vehicle connection is required. The prototype UI is in French.

**Limites** overlays measured current (blue) with candidate DCL (orange) and inverted CCL (green) as dashed steps. The 1:1 scale is provisional. The cursor shows raw 0x591 magnitudes. Deselect Courant to plot both raw limits with their original sign.

- Choose channels or a preset. Click a trace to pin the nearest sample, then hover over the legend to see each sample’s age. Press Escape to release. Drag horizontally to zoom and use **Vue entière** to reset.
- **Temps** displays elapsed time. **Distance** uses the last available odometer reading relative to the first, in 100 m steps. Switch back to time to separate stationary samples. **Vmin la plus basse** jumps to the lowest recorded voltage.
- Other channels show their last sample at or before the cursor, up to 2.5 seconds old. Positive current means discharge. The 2.80 and 3.00 V guides are fixed examples. Group voltages, temperatures and current limits are experimental.
- The prototype reads complete GZIP log and CSV segments in memory. It skips partial segments and does not verify the SHA-256 manifest. Limits are 256 MiB per TAR and 384 MiB decompressed. No multi-trip overlay, server library or export yet.
- Run `node amianalyzer/check.mjs` from the repository root with Node.js 22 or later. Optional local TAR filenames can follow the command. Do not commit private recordings.
