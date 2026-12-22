---
paths:
  - "src/**/ThemeManager*"
  - "src/**/controls/theme/**"
  - "src/**/EditorFont*"
  - "src/**/DialogTheming*"
  - "src/**/DialogHelper*"
  - "src/**/CodeAreaFontZoom*"
  - "src/**/XmlCodeEditorV2*"
  - "src/**/JsonCodeEditor*"
  - "src/**/SettingsPanel*"
  - "src/**/GridFont*"
  - "src/main/resources/css/**"
  - "src/main/resources/scss/**"
---

# Appearance (theme mode, accent colour)

`controls/shell/ThemeManager`: `ui.theme` = `light|dark|system` (`Mode`; `applyMode` stores the mode,
`currentIsDark()` resolves `SYSTEM` via `Platform.getPreferences().getColorScheme()` and follows OS changes —
store the mode, never its resolution). Every window's scene gets the shown scheme pinned (`Scene.getPreferences().setColorScheme`, `pinColorScheme`, also windows opened later via a `Window.getWindows()` listener): an unpinned JavaFX 24+ scene re-applies its whole CSS when the OS switches light/dark (multi-second stalls with a fixed theme); our sheets use no `@media`. `ui.accent` = preset id of `controls/theme/AccentPalette` or `#rrggbb`:
`AccentPalette.light/dark` derive the primary family (`-fxt-primary`, `-primary-text`, `-primary-fill`,
`-primary-strong`, `-bg-subtle`, `-tool-primary-*`) with WCAG adjustment; Java gets them through
`DesignTokens.setOverrides` (`ColorToken.color` = override or `defaultColor`), CSS through a `data:` "appearance"
stylesheet inserted right after `design-tokens.css` wherever that sheet is declared (`syncAppearanceSheet`, also
in `DialogTheming`, `DialogHelper.getThemeStylesheets`, popups). Accent colours in the theme sheets must be
tokens (`-fxt-primary*`), never hex. Settings → Appearance: Theme (Light/Dark/System) and Accent colour cards,
both applied at once and lockable (`policyKeys`).
Editor font: `controls/shared/EditorFont` (`editor.font.family` / `.size` (pt) / `editor.lineSpacing` /
`editor.zoom.remember`; observable `settingsProperty()`); `XmlCodeEditorV2`, `JsonCodeEditor` and every
`CodeAreaFontZoom.install` area (same number in px) follow it via weak listeners. JavaFX CSS takes ONE
`-fx-font-family` (a comma list breaks the whole inline style) — `Settings.cssFamily()` resolves the first
installed fallback. Line spacing = a per-area `data:` sheet padding `.paragraph-box` (`applyLineSpacing`).
Ctrl+wheel with "remember" → `EditorFont.zoomTo` (all editors, saved after 600 ms); without → per editor.
UI text size / font: `controls/theme/Typography` (`ui.font.size` small|normal|large|xlarge, `ui.font.family`).
JavaFX has no `rem` and `em` font sizes compound with the parent, so px are NOT converted: `Typography.css`
re-states every `-fx-font-size` / `-fx-tab-min|max-height` rule of app-theme, fxt-theme, light-theme and
unified-shell.css with the same selector, scaled (and Inter rules with the chosen family), as a `data:` sheet
right after `unified-shell.css` (`ThemeManager.typographySheet`, placed by the same `syncAppearanceSheet`;
the two generated sheets are told apart by a fixed 33-byte header → fixed base64 prefix). Normal + Inter =
no sheet. `.fxt-activity-*` (fixed 56 px rail) is not scaled. Never an inline `-fx-font-size` (Java or FXML):
labels take a size class `fxt-text-2xs|xs|sm|md|base|lg|xl|2xl` (9–18 px) or `fxt-mono-text`, plain popups
outside the shell sheets `Typography.fontSize(px)`; `InlineFontSizeGuardTest` enforces it. An inline font-family
list (`'A', 'B', monospace`) makes JavaFX drop the whole inline style — use one family or a class.
Syntax colours: every highlighter class (`tagmark/paren/anytag/attribute/avalue/comment`, `json-*`, legacy
`xml-*`) fills with a `-fxt-code-*` token (`CODE_TEXT/ELEM/ATTR/VAL/PUNCT/COMMENT/NUMBER/KEYWORD/DECL`) in every
sheet — never hex. `controls/theme/SyntaxSchemes` (schemes, `Role`, `syntax.scheme`, `syntax.color.<role>.<light|dark>`,
contrast-adjusted except the default) → merged with the accent into `DesignTokens.setOverrides` + the appearance
sheet (`ThemeManager.loadAccent`, `setSyntaxScheme` / `setSyntaxColor` / `resetSyntaxColors`); grid values follow
through the tokens.
High contrast (`ui.contrast.high`, `controls/theme/HighContrast`): raises the text tokens to 7:1 and border tokens to
4.5:1 on the current values (after accent + syntax) in `loadAccent`, plus `-fx-focus-color` in the appearance sheet.
Density (`ui.density`, `Typography.Density`), vertical room only: the typography sheet re-states top/bottom of
`-fx-padding`, `-fx-spacing`, `-fx-vgap` ×factor (heights only when roomier) and Modena's cell/menu-item paddings;
`controls/theme/DensityScaler` does the same for values set in FXML/code (`StyleOrigin.USER` only, original kept
in node properties, children/tabs/split/scroll content watched), run from `ThemeManager.syncAppearanceSheet`. The grid's `GridFont` family = the editor
font, resolved once at class load (painter caches fonts and widths).
