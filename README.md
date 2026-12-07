# Literary Watch Face

This project is a showcase of my love for literature and thought it would be nifty to create a watch face based on other applications I have seen.

The awake face shows a passage matching the watch's local hour and minute. Its time phrase is highlighted in a separate color, a tiny customizable complication and a wide or split header appear above, and the book title and author appear below. The defaults are battery percentage and a wide day/date header. The watch face editor's **Always-on display** setting defaults to **Full quote** (dim gray passage, bold white time phrase, and title/author), preserving the awake quote's placement. **Time phrase only** displays an enlarged white phrase centered horizontally and vertically within the usual quote area. Waking restores the original full quote layout.

This is a **Watch Face Format (WFF) version 5** resource-only app, with minimum Android API 37. Gradle parses the literature file on your computer and generates XML; Wear OS selects and renders it without an app timer or runtime CSV parser. WFF 5 provides native vertical text alignment, used for phrase-only AoD and header complications so centering follows the watch's actual font metrics and automatic sizing.

## Main files

| Edit this | To change |
| --- | --- |
| `literature/litclock_annotated.csv` | Passages, time phrases, book titles, authors, and time mappings |
| `watchface/src/main/watchface-template.xml` | Layout, fonts, colors, backgrounds, complications, attribution, fallback, and ambient appearance |
| `watchface/src/main/res/values/strings.xml` | Displayed face name, editor labels, and missing-passage message |
| `watchface/src/main/res/drawable/` | Images and the static picker preview |
| `watchface/src/main/res/font/` | Optional custom fonts; create the folder when needed |
| `watchface/src/main/res/xml/watch_face_info.xml` | Face metadata and picker-preview reference |
| `watchface/build.gradle.kts` | Input filename, generator wiring, app ID, SDK requirements, and version |
| `buildSrc/src/main/java/literary/LiteratureGenerator.java` | Parsing, highlighting, daily rotation, missing-minute handling, and resource escaping |

**Edit the template and source data, not the generated watchface.xml.** Each Android build runs `generateLiteratureResources` automatically when its inputs change. Generated files are under `watchface/build/generated/literature/res/` and are intentionally ignored by Git. Build logic stays in buildSrc and is not packaged into the watch APK.

## Literature file format and selection

Each nonblank UTF-8 line has exactly six literal pipe-separated fields, with no header:

```text
HH:mm|time phrase|full passage|book title|author|sfw/nsfw
```

Quotation marks belong to the passage; this is not a quoted RFC CSV dialect. A literal `|` inside a field is unsupported. Times must be zero-padded 24-hour values from `00:00` to `23:59`. The sixth field is ignored as requested, so all supplied content is eligible.

The full passage is retained. Time-phrase matching ignores case, preserves the actual wording/case in the passage, and highlights every matching occurrence. Static literature is written as escaped XML text inside Font elements, preserving punctuation, quotes, percent signs, line breaks, and spaces between colored runs. It does not allocate thousands of live Template/Parameter bindings or a duplicate generated Android string table. Source `<br>`, `<br/>`, and `<br />` tags become line breaks; the file's stray `<time/>` / `</time>` markers are removed.

For minutes with multiple entries, the selected row is `DAY_OF_YEAR % number_of_entries`, in original file order. Selection is stable throughout that minute and rotates on different dates. It follows the watch's local date and time, independently of the 12/24-hour notation used by the fallback clock.

Author names remain literal text, selected by numeric hour/minute/day conditions. Repeated names with identical layouts are shared across hours to limit scene objects without passing author text through string-valued lookups.

The supplied file currently has **3,626 passages covering 1,432 minutes**. These eight times have no entries:

`06:07`, `06:18`, `08:21`, `10:28`, `11:46`, `12:31`, `13:36`, `18:44`.

At those times, the central area shows “No passage for this minute.” and the actual digital time. It does not substitute a quote describing a different time or attribute the fallback to a book. Add rows for those times to replace the fallback. The build writes coverage details to `watchface/build/reports/literature/generation.json`.

Invalid rows fail the build with a source line number instead of silently losing passages. After editing data, rebuild and reinstall the APK. To rename the input file, update `literatureFile` in the module's build.gradle.kts.

## Layout and text size

The template uses a 450 by 450 logical canvas, scaled by Wear OS. `(0, 0)` is the upper-left; `(225, 225)` is the center. Group coordinates are relative to their parents. Increasing `x` moves right and increasing `y` moves down. A group's bounds do not automatically resize its children or fonts.

| Element in the template | Position and bounds | Styling |
| --- | --- | --- |
| `top_complication` (slot 1) | x=165, y=20, 120 by 24 | Battery percentage and a filled battery icon by default; short text or a monochrome icon also supported; awake only |
| `header_complication` (slot 2) | x=85, y=52, 280 by 58 | Wide layout; day/date by default, with centered short or long text and optional title/image; awake only |
| Header left (slot 3) and right (slot 4) | x=85 and x=235, y=52, each 130 by 58 | Split layout; independent short or long text selections, day/date on the left and Empty on the right by default, separated by a dot; awake only |
| `quote_body` | x=50, y=110, 350 by 252 | Full passage; size up to 32, fitted and vertically centered within this area during generation |
| `book_title` | x=85, y=364, 280 by 32 | Up to size 16, up to two lines, pre-fitted with automatic sizing |
| `book_author` | x=105, y=400, 240 by 18 | Up to size 13, pre-fitted on a separate line |
| Generated ambient quote bodies | Same fitted bounds as their awake quote | Phrase-only: white/transparent; Full quote: white time phrase, gray body and attribution |

Keep the template's `quote_body`, `book_title`, and `book_author` names: the generator uses them to locate the fields. The two Font elements in quote_body are prototypes for ordinary and highlighted text. Keep them in that order and use the same starting size/family so inline segments scale together. Separate title and author fields give reliable line placement on the native renderer.

The quote area's template bounds define its available space. For each generated passage, the text box is shortened to its measured wrapped height (including a small safety margin) and centered vertically in that area. Short passages therefore sit near the middle instead of starting at the top. Horizontal alignment remains centered. The header extends from y=52 to y=110, where the quote area begins. The passage area is centered at y=236 and ends at y=362; awake and Full quote AoD share its fitted placement. The battery slot, title, and author keep their positions. There is no additional complication row below the quote.

Phrase-only AoD keeps the full 350 by 252 quote area at x=50, y=110. Its `Text` sets `verticalAlign="CENTER"` and `align="CENTER"`, allowing the renderer to center the actual text after wrapping and auto-sizing. It does not use the shortened passage-box estimate for placement. The missing-passage fallback uses the same updated outer area.

The generator measures Unicode wrapping, explicit line breaks, and bold highlight runs, then chooses a font size that fits with spare room for device font differences. The passage also uses `isAutoSize="TRUE"`, `maxLines="32"`, and `ellipsis="FALSE"` as a device adjustment, without deliberately truncating the quote. Some native runtimes can clip mixed-style text when relying only on auto-size, which is why the build pre-fits each entry. The body has a 12-unit minimum; an entry that cannot fit at that size fails generation with its line number. Titles fit down to size 12 and authors to size 8 when needed. Test long additions or custom fonts on your watch.

Theme and Always-on display remain available in the editor. **Header layout** selects **Wide** (default) or **Split**. Then open **Complications** to choose **Top (small)** and the header slots enabled by that layout: **Header (wide)** or **Header (left)** and **Header (right)**. Select **Empty** to hide any slot; this replaces the old Show date toggle. Existing saved Show date preferences no longer control the header. The optional Show title and author toggle was removed to avoid thousands of per-entry visibility bindings that exhausted the watch renderer's heap. Title and author remain visible when awake and in Full quote AoD. To hide them permanently, set `alpha="0"` on both PartText fields in the template and rebuild.

## Header complications

The slots can be reassigned to compatible providers installed on the watch:

- **Top (small)** supports `RANGED_VALUE`, `SHORT_TEXT`, `MONOCHROMATIC_IMAGE`, and `EMPTY`, defaulting to `WATCH_BATTERY` as a ranged value. Ranged and short-text values always show a percentage beside a filled battery icon, without duplicating an existing percent sign. Saved short-text battery selections remain supported, with icon fill derived from the provider's numeric text, with or without a trailing `%`. The icon follows that selected provider's value rather than a separate watch-battery reading. An icon-only provider is centered at 20 by 20 units.
- **Header (wide)** supports `LONG_TEXT`, `SHORT_TEXT`, and `EMPTY`, defaulting to `DAY_AND_DATE` as short text. All text is centered horizontally. Short text joins an optional title and value, with an optional centered icon above the value. Rich long text keeps its gray title (size 13) and highlighted-color body (size 16) in separate fields, preserving distinct lines without a colon. The title ends at y=28 and the body starts there, placing the usual two-line display around the row's center. Longer content moves that boundary up to y=20, leaving a taller body box within the same row. The body can wrap to two lines, with `lineSpacing="-2"`; without a title it uses the full 58-unit height, centered, with up to three lines. An optional 16-unit image stays vertically centered beside the two text fields. The text column estimates a suitable width from the provider strings, bounded between 32 and 224 units, and the icon/column pair is centered as a group with an 8-unit gap. Short weather values therefore keep their icon nearby, while longer summaries retain a wider column. Without an image, text uses the full centered width. Monochrome icons use the theme's header color; small images use their original colors.
- **Header (left)** and **Header (right)** offer two independent selections in Split layout, with a dot between them. Both support `LONG_TEXT`, `SHORT_TEXT`, and `EMPTY`. Rich text uses the same separate title and body fields as Wide. Text aligns toward the separator: the left side uses `END`, the right side `START`, and icon positions mirror one another near the dot. Their 16-unit icons stay centered at y=21 within the row, regardless of whether a title is present. Without a title, the body centers vertically in the full row. The left defaults to day/date and the right to Empty. Their narrower bounds suit compact information; Wide leaves more room for detailed summaries.

The generator creates eleven white battery bitmaps in 10% fill increments, from empty to full, using Java2D during the build. Each 120 by 96 image includes bottom padding; displaying it as a 20 by 16 inline image raises the visible battery shape slightly to align with the percentage text. The watch receives those static drawable resources and selects the appropriate level from the complication value; no battery drawing code is packaged into the resource-only watch face.

The provider supplies the displayed text, so day/date formatting can differ from the old built-in date string. At a Glance, weather, and event summaries are options only if the installed provider exposes a supported type in the watch's picker; the face does not install or recreate these services. Long content auto-sizes down to the renderer's 12-unit minimum and uses an ellipsis when it still cannot fit. The provider controls any action when a populated complication is tapped.

At a Glance chooses its content from the current context; Google documents weather, events/tasks, flights, and time-to-leave information. The face displays the title, text, and image that Google supplies and cannot request a whole suite of items at once or force a particular category. Weather alone can be consistent with what the provider currently considers relevant; it does not establish that more supplied text was clipped. Wide and both Split slots list `LONG_TEXT` before `SHORT_TEXT` to prefer richer compatible content. If At a Glance was selected as short text before this change, reselect it after installing so the picker can renegotiate the type, including in Split; this does not guarantee that Google will supply more information. See [Google's Wear At a Glance guide](https://support.google.com/wearos/answer/14881039) and the [WFF data/rendering model](https://developer.android.com/training/wearables/wff/complications).

Keep the slot IDs stable to preserve saved provider choices. The existing wide slot keeps ID 2; Split uses separate IDs 3 and 4 so its selections do not overwrite the wide selection. Slots are direct children of `Scene`, with their own ambient visibility variants; `Group` cannot contain a `ComplicationSlot`. All header slots disappear in either always-on style, and selecting Empty renders nothing.

## Colors and fonts

Each theme's ColorOption now contains five `#AARRGGBB` colors:

| Index | Role |
| --- | --- |
| 0 | Awake background |
| 1 | Normal passage text |
| 2 | Header complication text and monochrome icons |
| 3 | Book title, author, small complication, and header complication titles |
| 4 | Highlighted time phrase |

Change the fifth color to change the highlight without changing the header complications. The Ink and Forest highlights use gold and green; the Monochrome theme uses a blue time highlight so it still differs from white body text. `FF` is opaque; `#FF000000` is black and `#FFFFFFFF` is white.

Add a theme by duplicating a ColorOption with a unique ID and five colors, adding its displayName string, and optionally changing the ColorConfiguration defaultValue. Saved editor choices can override new defaults.

For a custom font, add a licensed file such as `res/font/book_serif.ttf` and use `family="book_serif"`. Bare resource names are required in WFF. Apply it to both quote Font prototypes, and to the title/author if desired. Font `size`, `weight`, `slant`, and `color` control appearance; the highlighted prototype is bold by default. See [Font](https://developer.android.com/reference/wear-os/wff/group/part/text/font) and [Text](https://developer.android.com/reference/wear-os/wff/group/part/text/text).

## Backgrounds, shapes, and extra information

The background group appears before all text and disappears in ambient mode, exposing the black Scene. To add an image, put `background.png` in `watchface/src/main/res/drawable/` and add this inside the background group after its PartDraw:

```xml
<PartImage name="background_image" x="0" y="0" width="450" height="450">
    <Image resource="background" />
</PartImage>
```

Use the bare filename without extension, not `@drawable/background`. Later layers appear over earlier ones. Prepare an appropriately sized square image rather than a full-resolution camera photo.

For a divider between the passage and footer, add this directly inside Scene (its own Variant hides it in ambient mode):

```xml
<PartDraw name="divider" x="175" y="360" width="100" height="2">
    <Variant mode="AMBIENT" target="alpha" value="0" />
    <Rectangle x="0" y="0" width="100" height="2">
        <Fill color="[CONFIGURATION.theme.2]" />
    </Rectangle>
</PartDraw>
```

Other text can use Template/Parameter with live [data sources](https://developer.android.com/reference/wear-os/wff/common/attributes/source-type), such as BATTERY_PERCENT. Place it without overlapping the header complications, passage, or attribution. For more user-selected app data, add a ComplicationSlot directly inside Scene with appropriate bounds and supported rendering types; see [complications](https://developer.android.com/training/wearables/wff/complications).

## Ambient mode and fallback time

Open the watch face editor and choose **Always-on display**:

On the watch, hold the face, choose Edit/Customize (the pencil button), and navigate to Always-on display. The project's watch_face_info.xml declares Editable=true so the editor is exposed by the face picker.

- **Time phrase only**: the phrase appears once in bold white (`#FFFFFFFF`), enlarged and centered horizontally and vertically within the usual 350 by 252 quote area. Surrounding words and attribution are hidden.
- **Full quote** (default): the passage is gray (`#FF999999`), time phrases stay bold white, and title/author are dim gray (`#FF888888`). Placement and wrapping match the awake quote.

Both modes use a black background. Header complications remain awake-only. Waking restores the colored full quote in place. There is no separate large digital clock for covered minutes.

Mode visibility is applied to the persistent literature_active and literature_ambient parent groups, outside all hour/minute/day Conditions. The minute-changing branches contain no ambient Variants. New quotes therefore inherit the current visibility immediately, even when the minute changes while the watch remains asleep; a wake/timeout cycle is not required. Awake and ambient selections share the same fitted geometry, typography, selection expressions, and literal text, with unique expression/group names. Both AoD options reuse one ambient selection tree: a named color palette makes the surrounding text and attribution transparent or gray. This keeps the editor's memory use lower than maintaining a separate selection tree for each option.

The real watch's renderer has a smaller heap than the emulator. To leave room for both the live face and editor preview, generation strips scene-formatting whitespace and comments, flattens neutral per-entry groups, and avoids per-entry visibility bindings. Literal passage spacing is preserved. Keep ambient visibility on the outer groups: Variants inside changing minute branches can reset to awake styling on minute rollover.

The editor option uses ColorConfiguration ID `aod_mode`, with named option IDs `phrase` and `full`. Scroll or turn the crown between Time phrase only and Full quote. Change its defaultValue in the template to change the initial choice; saved user selections take precedence. To adjust full-quote gray levels, edit its ColorOption palettes in the template. Keep the time phrase white and keep the mode Variants on the outer groups when changing the layout.

For the eight minutes without a matching passage, the numeric fallback is still available: the awake message disappears while idle, leaving only a white numeric time in the same place as the awake fallback. Its TimeText elements use `format="hh:mm" hourFormat="SYNC_TO_DEVICE"`. For fixed 24-hour notation use `hourFormat="24"`; for 12-hour notation use `"12"`. `format="h:mm"` removes a leading hour zero. These numeric format changes do not affect literature selection. See [TimeText](https://developer.android.com/reference/wear-os/wff/clock/time-text).

## Build and verify

In Android Studio, sync, select a compatible Wear OS emulator/watch, and run the watch face configuration. Alternatively, in PowerShell at the project root:

```powershell
.\gradlew.bat :watchface:assembleDebug :watchface:lintDebug :watchface:assembleRelease
.\gradlew.bat -p buildSrc test
```

The tests cover record validation, exact-case highlighting, repeated phrases, Android escaping, conservative text fitting, vertical centering, identical awake/ambient typography and wrapping, ambient visibility and white phrase colors, header slot registration and bounds, generated references, midnight and day rotation, all 1,440 minutes on representative dates, and retention of every supplied passage. A malformed or missing input file stops generation.

Use Android Studio's bundled JDK as JAVA_HOME if your terminal has no Java configured. The debug APK is `watchface/build/outputs/apk/debug/watchface-debug.apk`. The release APK is unsigned until release signing is configured.

APK compilation is not a WFF schema check. Use Android Studio's WFF inspections or Google's [WFF validator](https://github.com/google/watchface/tree/main/third_party/wff) against the **generated** XML:

```powershell
java -jar C:\path\to\wff-validator.jar 5 .\watchface\build\generated\literature\res\raw\watchface.xml
```

Check long passages, all three themes, Wide and Split header layouts, the enabled complication pickers (including Empty, an icon-only top provider, and a long-text header provider), missing minutes, and active/ambient transitions on your device. Also check providers with and without optional titles/images, compare blocks of one to three lines across the split row, and verify their tap actions. Confirm percentage text with and without a supplied percent sign does not duplicate it. Logcat's runtime logs help diagnose missing fonts/resources. For publishing, also run Google's memory-footprint checks; see [WFF debugging](https://developer.android.com/training/wearables/wff/debug) and [setup](https://developer.android.com/training/wearables/wff/setup).

`res/drawable/preview.png` remains the original static picker image, independent of the live layout. Replace it with a representative screenshot once the design is settled.

## Project settings

The project uses minSdk 37, compileSdk 37, and targetSdk 37, with WFF v5 for native vertical text alignment. Devices must support WFF v5. Check [WFF versions](https://developer.android.com/training/wearables/wff) before changing device support or copying newer XML attributes.

The displayed name is watch_face_name in strings.xml; applicationId in the module Gradle file is the installation identity. Change the example applicationId before publishing and keep it stable for subsequent updates. Increment versionCode for published updates. The manifest's hasCode=false is intentional.

raw/keep.xml preserves WFF resources looked up by bare name during release shrinking. Do not remove label/message strings because ordinary Android code does not reference them. Literature itself is static XML text. If a source edit appears ineffective, rebuild/reinstall, verify active versus ambient mode, and check saved editor settings.

