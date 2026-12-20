# Bundled portal fonts

The online portal loads **Source Sans 3** (400/500/600/700) and
**Source Serif 4** (560/700) from Google Fonts. The Android app
bundles subset static TTFs of the same families so native offline
screens use the same typefaces with no network and no downloadable
-fonts dependency (API 23 safe).

## Files (`app/src/main/assets/fonts/`)

| File | Family / weight | Size |
|---|---|---:|
| `source_sans_3_regular.ttf` | Source Sans 3 400 | 61,232 B |
| `source_sans_3_medium.ttf` | Source Sans 3 500 | 61,248 B |
| `source_sans_3_semibold.ttf` | Source Sans 3 600 | 61,284 B |
| `source_sans_3_bold.ttf` | Source Sans 3 700 | 61,192 B |
| `source_serif_4_semibold.ttf` | Source Serif 4 600 | 76,592 B |
| `source_serif_4_bold.ttf` | Source Serif 4 700 | 76,580 B |
| `OFL-SourceSans3.txt` | SIL OFL 1.1 licence | 4,579 B |
| `OFL-SourceSerif4.txt` | SIL OFL 1.1 licence | 4,400 B |

Total fonts: 398,128 B (~389 KiB), down from 1,328,084 B for the
full static instances.

## Provenance

Downloaded 2026-12-20 from Google Fonts (the same distribution the
portal uses): Source Sans 3 v20 and Source Serif 4 v15 static TTF
instances from `fonts.gstatic.com`, licence texts from
`github.com/google/fonts` (`ofl/sourcesans3/OFL.txt`,
`ofl/sourceserif4/OFL.txt`). Both families are licensed under the
**SIL Open Font License 1.1**; the full licence texts ship in
`assets/fonts/` next to the font files, as the OFL requires.
Source Sans carries the Reserved Font Name "Source"; the bundled
files are unmodified-glyph subsets distributed under the original
family names for use inside this app, with the licence included.

## Subsetting

`fontTools.subset` (4.46.0), keeping name records and
`kern,liga,clig,tnum,frac` layout features, glyph coverage:
U+0000–00FF, U+0100–024F (Latin Extended-A/B), U+2000–206F
(punctuation), U+20A0–20BF (currency), U+2100–214F, U+2190–21FF
(arrows), U+2200–22FF, U+25A0–25FF, U+2600–27FF (symbols/dingbats),
U+FEFF, U+FFFD. That covers English/Kiswahili names with accents,
report-card punctuation, stars/checks and arrows. Characters
outside the subset fall back to the platform font automatically.

## Weight note

The portal requests Source Serif 4 weight 560 for headings; Google
Fonts publishes no static 560 instance (the CSS API snaps it to
500/600), so headings bundle/use **600**, the closest static
instance above 560. Serif 700 is bundled for drawer/report
emphasis. Wiring is in `shell/PortalUi.java`
(`PortalUi.sans(context, weight)` / `PortalUi.serif(context,
weight)`), cached, with platform-font fallback if an asset is
missing. Report PDFs use the same typefaces via
`ReportPdfWriter.write(..., context)`.


Fonts are stored base64-encoded (`*.ttf.b64`) because the repository
push path is text-only; the app decodes them into its cache directory
on first use. Decoded bytes are identical to the subset TTFs above.
