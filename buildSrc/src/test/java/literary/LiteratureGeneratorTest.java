package literary;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

public class LiteratureGeneratorTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final Path root = Path.of(System.getProperty("literature.projectRoot"));
    private final Map<Document, Element> selectionRoots = new java.util.IdentityHashMap<>();
    private final Map<Document, Map<String, Element>> modeRoots = new java.util.IdentityHashMap<>();

    @Test public void parsesLiteralPipesAndPreservesQuotationMarksAndContentRating() throws Exception {
        Path source = input("\uFEFF23:59|a minute|\"A minute\", she said.<br/>Then 100% silence.|Book & sequel|O'Neil|nsfw\n");
        var passage = LiteratureGenerator.parse(source).get(0);
        assertEquals(1439, passage.minute());
        assertEquals("\"A minute\", she said.\nThen 100% silence.", passage.text());
        assertEquals("Book & sequel", passage.title());
        assertEquals("O'Neil", passage.author());
    }

    @Test public void literalHighlightPreservesCaseAndAllRepeatedOccurrences() {
        var passage = new LiteratureGenerator.Passage(1, 0, "a.m. (12)",
                "Before A.M. (12), then a.m. (12) afterward.", "Title", "Author");
        var runs = LiteratureGenerator.runs(passage);
        assertEquals(passage.text(), runs.stream().map(LiteratureGenerator.Run::text).reduce("", String::concat));
        assertEquals(List.of("A.M. (12)", "a.m. (12)"), runs.stream()
                .filter(LiteratureGenerator.Run::highlighted).map(LiteratureGenerator.Run::text).toList());
    }

    @Test public void rejectsBrokenRecordsWithLineNumbers() throws Exception {
        for (String row : List.of(
                "24:00|midnight|At midnight.|T|A|sfw",
                "1:00|one|It is one.|T|A|sfw",
                "01:00|two|It is one.|T|A|sfw",
                "01:00||It is one.|T|A|sfw",
                "01:00|one|It is one.|T|A")) {
            IOException error = assertThrows(IOException.class, () -> LiteratureGenerator.parse(input(row)));
            assertTrue(error.getMessage(), error.getMessage().contains("line 1"));
        }
        assertThrows(IOException.class, () -> LiteratureGenerator.parse(input("\n")));
    }

    @Test public void preservesLiteralSpacesQuotesPercentAndXmlCharacters() throws Exception {
        String passage = "Before \"MIDNIGHT\", O'Neil saw 100% & a \\ path.<br/>The end.";
        var generated = generate(input("00:00|midnight|" + passage + "|Book & title|O'Neil|sfw\n"));
        Element body = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_quote_body");
        assertEquals(passage.replace("<br/>", "\n"), firstChild(body, "Text").getTextContent());
        assertEquals(0, body.getElementsByTagName("Parameter").getLength());
    }

    @Test public void sharedTextPreservesQuotesBackslashesLineBreaksAndPercent() throws Exception {
        var generated = generate(input("00:00|midnight|At MIDNIGHT.|A \"quoted\" \\ title<br/>100% & more|O'Neil|sfw\n"
                + "00:00|midnight|At midnight.|Other title|Other author|sfw\n"));
        Element title = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_book_title");
        assertEquals("A \"quoted\" \\ title\n100% & more", title.getTextContent());
    }

    @Test public void authorsRemainLiteralAndShareNamesAcrossHoursAndDailyChoices() throws Exception {
        Path source = input("00:00|midnight|At midnight.|Book|O'Neil \\ 100%|sfw\n"
                + "00:00|midnight|After midnight.|Book|Other author|sfw\n"
                + "00:00|midnight|Before midnight.|Book|O'Neil \\ 100%|sfw\n"
                + "00:01|one|At one.|Book|O'Neil \\ 100%|sfw\n"
                + "01:00|one|At one.|Book|Other author|sfw\n"
                + "23:59|one|Only one minute.|Book|O'Neil \\ 100%|sfw\n");
        var generated = generateRaw(source);
        var minutes = LiteratureGenerator.byMinute(LiteratureGenerator.parse(source));
        for (String mode : List.of("literature_active", "ambient_quote")) {
            Element container = LiteratureGenerator.find(generated.face().getDocumentElement(), "Group", mode);
            List<SharedAuthor> authors = sharedAuthors(container);
            assertEquals("Identical names/layouts must be pooled across hours", 2, authors.size());
            for (SharedAuthor author : authors) {
                assertEquals("Author names must never be expression results", 0,
                        author.part().getElementsByTagName("Parameter").getLength());
                assertEquals("400", author.part().getAttribute("y"));
                assertEquals("13", ((Element) author.part().getElementsByTagName("Font").item(0)).getAttribute("size"));
            }
            for (int minute : new int[] {0, 1, 2, 60, 61, 1439}) {
                for (int day : new int[] {1, 2, 3, 4, 365, 366}) {
                    var choices = minutes.get(minute);
                    List<String> expected = choices == null ? List.of() : List.of(choices.get(day % choices.size()).author());
                    List<String> actual = new ArrayList<>();
                    for (SharedAuthor author : authors) {
                        if (author.selection().matches(minute, day)) actual.add(author.part().getTextContent());
                    }
                    assertEquals(mode + ", minute " + minute + ", day " + day, expected, actual);
                }
            }
        }
    }

    @Test public void fitsLongMultilinePassagesAndMeasuresHighlightedText() throws Exception {
        var passage = new LiteratureGenerator.Passage(1, 0, "midnight",
                ("A long passage with MIDNIGHT in the middle, and more words to follow. ").repeat(8)
                        + "\nA final line.", "Title", "Author");
        var runs = LiteratureGenerator.runs(passage);
        int size = LiteratureGenerator.fitSize(runs, 32, 12, 350, 266, 1, "passage");
        assertTrue(size >= 12 && size < 32);
        assertTrue(LiteratureGenerator.measuredHeight(runs, size, 350 * 0.94f) <= 260);
        assertThrows(IOException.class, () -> LiteratureGenerator.fitSize(runs, 32, 12, 30, 20, 1, "passage"));
    }

    @Test public void generatesCorrectMinuteDailyRotationFallbackAndInlineText() throws Exception {
        Path source = input("00:00|midnight|At MIDNIGHT, 100% & quiet.|Book One|Author One|sfw\n"
                + "00:00|midnight|It was midnight.|Book Two|Author Two|nsfw\n"
                + "23:59|one minute|Only one minute remained.|Last Book|Last Author|unknown\n");
        var generated = generate(source);
        assertEquals(3, generated.result().passageCount());
        assertEquals(2, generated.result().coveredMinutes());
        assertEquals(1438, generated.result().missingTimes().size());
        assertEquals("lit_1", selectionId(selected(generated.face(), 0, 2)));
        assertEquals("lit_2", selectionId(selected(generated.face(), 0, 3)));
        assertEquals("lit_3", selectionId(selected(generated.face(), 1439, 3)));
        assertEquals("missing_hour_6", selectionId(selected(generated.face(), 367, 3)));
        Element quote = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_quote_body");
        var fonts = quote.getElementsByTagName("Font");
        assertEquals(3, fonts.getLength());
        assertEquals("[CONFIGURATION.theme.4]", ((Element) fonts.item(1)).getAttribute("color"));
        assertEquals("BOLD", ((Element) fonts.item(1)).getAttribute("weight"));
        assertEquals("TRUE", ((Element) quote.getElementsByTagName("Text").item(0)).getAttribute("isAutoSize"));
        assertEquals("FALSE", ((Element) quote.getElementsByTagName("Text").item(0)).getAttribute("ellipsis"));
        // Adjacent inline runs must not gain indentation or lose boundary whitespace.
        assertEquals("At ", fonts.item(0).getTextContent());
        assertEquals("MIDNIGHT", fonts.item(1).getTextContent());
        assertEquals(", 100% & quiet.", fonts.item(2).getTextContent());
        assertEquals("Book One", LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_book_title").getElementsByTagName("Font").item(0).getTextContent());
        assertEquals("Author One", LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_book_author").getElementsByTagName("Font").item(0).getTextContent());
    }

    @Test public void centersShortAndWrappedPassagesWithinTheMainArea() throws Exception {
        Path source = input("00:00|midnight|At midnight.|Book|Author|sfw\n"
                + "00:01|midnight|" + ("At midnight the story continues with another sentence. ").repeat(8)
                + "|Book|Author|sfw\n");
        var generated = generate(source);
        Element shortBody = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_quote_body");
        Element longBody = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_2_quote_body");
        assertTrue(Integer.parseInt(shortBody.getAttribute("height")) < Integer.parseInt(longBody.getAttribute("height")));
        for (Element body : List.of(shortBody, longBody)) {
            int top = Integer.parseInt(body.getAttribute("y"));
            int height = Integer.parseInt(body.getAttribute("height"));
            assertEquals(236.0, top + height / 2.0, 0.5);
            assertTrue(top >= 110);
            assertTrue(top + height <= 362);
            assertEquals("350", body.getAttribute("width"));
        }
        Element header = LiteratureGenerator.find(generated.face().getDocumentElement(), "ComplicationSlot", "header_complication");
        Element top = LiteratureGenerator.find(generated.face().getDocumentElement(), "ComplicationSlot", "top_complication");
        Element attribution = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "lit_1_book_title");
        assertEquals("52", header.getAttribute("y"));
        assertEquals("20", top.getAttribute("y"));
        assertEquals("364", attribution.getAttribute("y"));
        Element fallback = LiteratureGenerator.find(generated.face().getDocumentElement(), "Group", "missing_hour_6");
        assertEquals("110", fallback.getAttribute("y"));
        assertEquals("252", fallback.getAttribute("height"));
    }

    @Test public void generatedHeaderSlotsStayEditableAndClearOfTheQuoteArea() throws Exception {
        var generated = generate(input("00:00|midnight|At midnight.|Book|Author|sfw\n"));
        var slots = children(firstChild(generated.face().getDocumentElement(), "Scene"), "ComplicationSlot");
        assertEquals("All layout slots must stay registered directly under Scene", 4, slots.size());
        assertEquals("Header slots must not be duplicated into minute branches", 4,
                generated.face().getElementsByTagName("ComplicationSlot").getLength());
        Set<String> ids = new HashSet<>();
        Map<String, Element> byId = new HashMap<>();
        Map<String, String> defaults = new HashMap<>();
        Map<String, String> alignment = Map.of("1", "CENTER", "2", "CENTER", "3", "END", "4", "START");
        for (Element slot : slots) {
            assertTrue("Slot IDs must be unique", ids.add(slot.getAttribute("slotId")));
            byId.put(slot.getAttribute("slotId"), slot);
            assertEquals("TRUE", slot.getAttribute("isCustomizable"));
            assertAmbientAlpha(slot, "0");
            Element policy = firstChild(slot, "DefaultProviderPolicy");
            defaults.put(slot.getAttribute("slotId"), policy.getAttribute("defaultSystemProvider"));
            Set<String> supported = Set.of(slot.getAttribute("supportedTypes").split(" "));
            assertTrue(supported.contains("SHORT_TEXT"));
            assertTrue(supported.contains("EMPTY"));
            Set<String> rendered = new HashSet<>();
            for (Element complication : children(slot, "Complication")) {
                rendered.add(complication.getAttribute("type"));
                if (complication.getAttribute("type").equals("EMPTY")) {
                    assertEquals("Empty must leave the header blank", 0, complication.getElementsByTagName("*").getLength());
                }
            }
            assertEquals(supported, rendered);
            int y = Integer.parseInt(slot.getAttribute("y"));
            int width = Integer.parseInt(slot.getAttribute("width"));
            int height = Integer.parseInt(slot.getAttribute("height"));
            assertTrue("Header must not overlap the quote area", y + height <= 110);
            var textLayouts = slot.getElementsByTagName("Text");
            for (int index = 0; index < textLayouts.getLength(); index++) {
                assertEquals("Alignment must hold with and without provider icons/titles in slot " + slot.getAttribute("slotId"),
                        alignment.get(slot.getAttribute("slotId")), ((Element) textLayouts.item(index)).getAttribute("align"));
            }
            // Check the base layout and both numeric alternatives for optional title/image layouts.
            for (String tag : List.of("PartText", "PartImage")) {
                var parts = slot.getElementsByTagName(tag);
                for (int partIndex = 0; partIndex < parts.getLength(); partIndex++) {
                    Element part = (Element) parts.item(partIndex);
                    for (int alternative = -1; alternative < 2; alternative++) {
                        int left = headerDimension(part, "x", alternative);
                        int top = headerDimension(part, "y", alternative);
                        int partWidth = headerDimension(part, "width", alternative);
                        int partHeight = headerDimension(part, "height", alternative);
                        assertTrue(part.getAttribute("name"), left >= 0 && top >= 0
                                && partWidth > 0 && partHeight > 0
                                && left + partWidth <= width && top + partHeight <= height);
                    }
                }
            }
        }
        assertEquals(Map.of("1", "WATCH_BATTERY", "2", "DAY_AND_DATE", "3", "DAY_AND_DATE", "4", "EMPTY"), defaults);
        assertEquals("RANGED_VALUE", firstChild(byId.get("1"), "DefaultProviderPolicy").getAttribute("defaultSystemProviderType"));
        for (String id : List.of("2", "3", "4")) {
            Element slot = byId.get(id);
            assertTrue("Both split slots must offer rich providers as well as Wide", slot.getAttribute("supportedTypes").contains("LONG_TEXT"));
            Element rich = children(slot, "Complication").stream()
                    .filter(element -> element.getAttribute("type").equals("LONG_TEXT")).findFirst().orElseThrow();
            int bodies = 0;
            int titles = 0;
            int titledBodies = 0;
            int plainBodies = 0;
            var parts = rich.getElementsByTagName("PartText");
            for (int index = 0; index < parts.getLength(); index++) {
                Element part = (Element) parts.item(index);
                var parameters = part.getElementsByTagName("Parameter");
                boolean hasTitle = false;
                boolean hasBody = false;
                for (int parameterIndex = 0; parameterIndex < parameters.getLength(); parameterIndex++) {
                    String expression = ((Element) parameters.item(parameterIndex)).getAttribute("expression");
                    assertFalse("Line breaks must stay outside native arithmetic expressions", expression.contains("\n"));
                    hasTitle |= expression.contains("[COMPLICATION.TITLE]");
                    hasBody |= expression.equals("[COMPLICATION.TEXT]");
                }
                assertFalse("Provider title and content must stay in separate text fields", hasTitle && hasBody);
                var templates = part.getElementsByTagName("Template");
                for (int templateIndex = 0; templateIndex < templates.getLength(); templateIndex++) {
                    String format = templates.item(templateIndex).getTextContent();
                    assertFalse("Separate fields must not depend on unsupported forced line breaks", format.contains("\n"));
                    assertFalse("Rich titles must not be joined to content with a colon", format.contains(":\u00a0"));
                }
                Element text = firstChild(part, "Text");
                if (hasTitle) {
                    titles++;
                    assertEquals("1", text.getAttribute("maxLines"));
                    assertEquals("BOTTOM", text.getAttribute("verticalAlign"));
                    assertEquals("0", part.getAttribute("y"));
                    assertEquals("28", part.getAttribute("height"));
                }
                if (!hasBody) continue;
                if (part.getAttribute("name").contains("_titled")) {
                    titledBodies++;
                    assertEquals("A rich title leaves two lines for its content", "2", text.getAttribute("maxLines"));
                    assertEquals("Content must begin below the title", "28", part.getAttribute("y"));
                    assertEquals("30", part.getAttribute("height"));
                    assertEquals("TOP", text.getAttribute("verticalAlign"));
                } else {
                    plainBodies++;
                    assertEquals("3", text.getAttribute("maxLines"));
                    assertEquals("CENTER", text.getAttribute("verticalAlign"));
                    assertEquals("0", part.getAttribute("y"));
                    assertEquals(slot.getAttribute("height"), part.getAttribute("height"));
                }
                bodies++;
            }
            assertEquals("Each rich provider needs one separate title field", 1, titles);
            assertEquals(2, bodies);
            assertEquals(1, titledBodies);
            assertEquals("A missing title needs its own centered body-only block", 1, plainBodies);
            Element title = (Element) java.util.stream.IntStream.range(0, parts.getLength())
                    .mapToObj(parts::item).filter(part -> ((Element) part).getAttribute("name").endsWith("_title"))
                    .findFirst().orElseThrow();
            Element body = (Element) java.util.stream.IntStream.range(0, parts.getLength())
                    .mapToObj(parts::item).filter(part -> ((Element) part).getAttribute("name").endsWith("_text_titled"))
                    .findFirst().orElseThrow();
            for (int alternative = -1; alternative < 2; alternative++) {
                assertEquals("Short and wrapped layouts must keep the title above its content",
                        headerDimension(title, "y", alternative) + headerDimension(title, "height", alternative),
                        headerDimension(body, "y", alternative));
                assertEquals("Extra content height must stay inside the header row", 58,
                        headerDimension(body, "y", alternative) + headerDimension(body, "height", alternative));
            }
            var images = rich.getElementsByTagName("PartImage");
            for (int index = 0; index < images.getLength(); index++) {
                Element image = (Element) images.item(index);
                for (int alternative = -1; alternative < 2; alternative++) {
                    assertEquals("Provider icons must share the separator's vertical center",
                            Integer.parseInt(slot.getAttribute("height")) / 2.0,
                            headerDimension(image, "y", alternative) + headerDimension(image, "height", alternative) / 2.0, 0.5);
                }
            }
        }

        Element configuration = children(firstChild(generated.face().getDocumentElement(), "UserConfigurations"), "ListConfiguration")
                .stream().filter(element -> element.getAttribute("id").equals("header_layout")).findFirst().orElseThrow();
        assertEquals("wide", configuration.getAttribute("defaultValue"));
        Map<String, Set<String>> expected = Map.of("wide", Set.of("2"), "split", Set.of("3", "4"));
        assertEquals(expected.size(), children(configuration, "ListOption").size());
        for (Element option : children(configuration, "ListOption")) {
            Set<String> selected = Set.of(option.getAttribute("complicationSlotIds").split(" "));
            assertEquals(expected.get(option.getAttribute("id")), selected);
            assertFalse("The top slot remains active across both layouts", selected.contains("1"));
            var active = new java.util.ArrayList<Element>();
            active.add(byId.get("1"));
            for (String id : selected) active.add(byId.get(id));
            for (int first = 0; first < active.size(); first++) {
                for (int second = first + 1; second < active.size(); second++) {
                    Element a = active.get(first);
                    Element b = active.get(second);
                    int ax = Integer.parseInt(a.getAttribute("x"));
                    int ay = Integer.parseInt(a.getAttribute("y"));
                    int bx = Integer.parseInt(b.getAttribute("x"));
                    int by = Integer.parseInt(b.getAttribute("y"));
                    assertTrue("Active complication tap regions must not overlap",
                            ax + Integer.parseInt(a.getAttribute("width")) <= bx
                                    || bx + Integer.parseInt(b.getAttribute("width")) <= ax
                                    || ay + Integer.parseInt(a.getAttribute("height")) <= by
                                    || by + Integer.parseInt(b.getAttribute("height")) <= ay);
                }
            }
        }
        Element separator = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText", "header_separator");
        assertEquals("split", ((Element) separator.getParentNode()).getAttribute("id"));
        assertAmbientAlpha(separator, "0");
    }

    /** Inspect geometric alternatives without duplicating WFF's provider-expression evaluator. */
    private static int headerDimension(Element part, String target, int alternative) {
        if (alternative < 0) return Integer.parseInt(part.getAttribute(target));
        for (Element transform : children(part, "Transform")) {
            if (!transform.getAttribute("target").equals(target)) continue;
            String expression = transform.getAttribute("value");
            // Fluid wide layouts are also checked with live native provider fixtures.
            if (expression.contains("clamp(")) return Integer.parseInt(part.getAttribute(target));
            var values = Pattern.compile("\\?\\s*(-?\\d+)\\s*:\\s*(-?\\d+)\\s*$").matcher(expression);
            assertTrue("Expected numeric geometry alternatives: " + expression, values.find());
            return Integer.parseInt(values.group(alternative + 1));
        }
        return Integer.parseInt(part.getAttribute(target));
    }

    @Test public void compactAmbientLayoutsKeepPersistentVisibilityAndFullQuoteGeometry() throws Exception {
        Path source = input("00:00|a quarter past one|Before A QUARTER PAST ONE, the story continues.<br/>Later, a quarter past one again.|Book|Author|sfw\n"
                + "00:01|two minutes|After TWO MINUTES, another passage begins.|Another book|Another author|sfw\n");
        var generated = generate(source);
        Element active = LiteratureGenerator.find(generated.face().getDocumentElement(), "Group", "literature_active");
        Element idleParent = LiteratureGenerator.find(generated.face().getDocumentElement(), "Group", "literature_ambient");
        assertAmbientAlpha(active, "0");
        assertAmbientAlpha(idleParent, "255");
        assertEquals("0", idleParent.getAttribute("alpha"));
        var configurations = generated.face().getElementsByTagName("ColorConfiguration");
        for (int index = 0; index < configurations.getLength(); index++) {
            Element configuration = (Element) configurations.item(index);
            if (configuration.getAttribute("id").equals("aod_mode")) {
                assertEquals("full", configuration.getAttribute("defaultValue"));
                assertEquals(List.of("phrase", "full"), children(configuration, "ColorOption").stream()
                        .map(option -> option.getAttribute("id")).toList());
            }
        }
        for (int minute : new int[] {0, 1}) {
            Element quote = selected(generated.face(), minute, 1);
            Element idleQuote = selectedMode(generated.face(), "ambient_phrase", minute, 1);
            assertEquals("Minute-switched branches must inherit visibility", 0, quote.getElementsByTagName("Variant").getLength());
            assertEquals(0, idleQuote.getElementsByTagName("Variant").getLength());
            String id = "lit_" + (minute + 1);
            Element awake = LiteratureGenerator.find(quote, "PartText", id + "_quote_body");
            Element ambient = LiteratureGenerator.find(idleQuote, "PartText", id + "_quote_body_ambient");
            for (String attribute : List.of("x", "y", "width", "height")) {
                assertEquals(attribute, awake.getAttribute(attribute), ambient.getAttribute(attribute));
            }
            var awakeFonts = children(firstChild(awake, "Text"), "Font");
            var ambientFonts = children(firstChild(ambient, "Text"), "Font");
            assertEquals(awakeFonts.size(), ambientFonts.size());
            for (int index = 0; index < awakeFonts.size(); index++) {
                Element normal = awakeFonts.get(index);
                Element idle = ambientFonts.get(index);
                boolean time = normal.getAttribute("color").equals("[CONFIGURATION.theme.4]");
                for (String attribute : List.of("family", "size", "weight", "slant", "letterSpacing")) {
                    assertEquals(attribute, normal.getAttribute(attribute), idle.getAttribute(attribute));
                }
                assertEquals(normal.getTextContent(), idle.getTextContent());
                assertEquals("#00000000", resolvedAodColor(generated.face(), idle, "phrase"));
                assertEquals(time ? "#FFFFFFFF" : "#FF999999", resolvedAodColor(generated.face(), idle, "full"));
            }
            Element phrase = LiteratureGenerator.find(idleQuote, "PartText", id + "_phrase_ambient");
            Element phraseFont = (Element) phrase.getElementsByTagName("Font").item(0);
            assertEquals(minute == 0 ? "A QUARTER PAST ONE" : "TWO MINUTES", phraseFont.getTextContent());
            assertEquals("#FFFFFFFF", resolvedAodColor(generated.face(), phraseFont, "phrase"));
            assertEquals("#00000000", resolvedAodColor(generated.face(), phraseFont, "full"));
            assertTrue(Integer.parseInt(phraseFont.getAttribute("size"))
                    > Integer.parseInt(awakeFonts.get(0).getAttribute("size")));
            assertEquals("BOLD", phraseFont.getAttribute("weight"));
            Element title = LiteratureGenerator.find(idleQuote, "PartText", id + "_book_title_ambient");
            Element author = LiteratureGenerator.find(idleQuote, "PartText", id + "_book_author_ambient");
            assertEquals("85", title.getAttribute("x"));
            assertEquals("364", title.getAttribute("y"));
            assertEquals("105", author.getAttribute("x"));
            assertEquals("400", author.getAttribute("y"));
            for (Element part : List.of(title, author)) {
                assertEquals("Per-entry visibility bindings must not exhaust the renderer heap", 0,
                        part.getElementsByTagName("Transform").getLength());
                Element font = (Element) part.getElementsByTagName("Font").item(0);
                assertEquals("#00000000", resolvedAodColor(generated.face(), font, "phrase"));
                assertEquals("#FF888888", resolvedAodColor(generated.face(), font, "full"));
            }
        }
        Element fallback = selectedMode(generated.face(), "ambient_full", 367, 1);
        assertEquals(0, fallback.getElementsByTagName("PartText").getLength());
        assertEquals(1, fallback.getElementsByTagName("TimeText").getLength());
        assertEquals("#FFFFFFFF", ((Element) fallback.getElementsByTagName("Font").item(0)).getAttribute("color"));
        var groups = generated.face().getElementsByTagName("Group");
        for (int index = 0; index < groups.getLength(); index++) {
            assertFalse("Redundant entry/attribution scene objects must be flattened",
                    ((Element) groups.item(index)).getAttribute("name").startsWith("lit_"));
        }
        assertAmbientAlpha(LiteratureGenerator.find(generated.face().getDocumentElement(), "Group", "background"), "0");
        for (Element slot : children(firstChild(generated.face().getDocumentElement(), "Scene"), "ComplicationSlot")) {
            assertAmbientAlpha(slot, "0");
        }
        assertEquals("Generated scene formatting must be removed", 2, active.getChildNodes().getLength());
    }

    @Test public void phraseOnlyFillsQuoteAreaForShortLongAndMultilinePhrases() throws Exception {
        List<String> phrases = List.of("ONE", "MIDNIGHT", "a quarter past eleven",
                "twenty-seven minutes before twelve", "Eleven\nminutes past\nmidnight");
        StringBuilder source = new StringBuilder();
        for (int index = 0; index < phrases.size(); index++) {
            String phrase = phrases.get(index).replace("\n", "<br/>");
            source.append("00:0").append(index).append("|").append(phrase)
                    .append("|Before ").append(phrase).append(", after ").append(phrase)
                    .append(".|Book|Author|sfw\n");
        }
        var generated = generate(input(source.toString()));
        for (int index = 0; index < phrases.size(); index++) {
            String phrase = phrases.get(index);
            Element part = LiteratureGenerator.find(generated.face().getDocumentElement(), "PartText",
                    "lit_" + (index + 1) + "_phrase_ambient");
            Element text = firstChild(part, "Text");
            Element font = firstChild(text, "Font");
            assertEquals(phrase, font.getTextContent());
            assertEquals(1, text.getElementsByTagName("Font").getLength());
            assertEquals("TRUE", text.getAttribute("isAutoSize"));
            assertEquals("FALSE", text.getAttribute("ellipsis"));
            assertEquals("CENTER", text.getAttribute("verticalAlign"));
            assertPhraseFitsQuoteArea(part, phrase);
            int size = Integer.parseInt(font.getAttribute("size"));
            // A larger font must fail somewhere: wrapping, height, or whole-word width.
            var largerFont = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, size + 1);
            var context = new java.awt.font.FontRenderContext(null, true, true);
            double widestWord = Pattern.compile("\\s+").splitAsStream(phrase)
                    .mapToDouble(word -> largerFont.getStringBounds(word, context).getWidth()).max().orElse(0);
            assertTrue("Phrase could be larger within the quote area: " + phrase,
                    widestWord > 350 * 0.94 || LiteratureGenerator.measuredHeight(
                            List.of(new LiteratureGenerator.Run(phrase, true)), size + 1, 350 * 0.94f) > 252 - 6);
        }
    }

    private static void assertPhraseFitsQuoteArea(Element part, String phrase) {
        int top = Integer.parseInt(part.getAttribute("y"));
        int width = Integer.parseInt(part.getAttribute("width"));
        int height = Integer.parseInt(part.getAttribute("height"));
        int size = Integer.parseInt(((Element) part.getElementsByTagName("Font").item(0)).getAttribute("size"));
        assertEquals("50", part.getAttribute("x"));
        assertEquals(350, width);
        assertEquals("Native centering must use the full quote area", 110, top);
        assertEquals(252, height);
        assertEquals("CENTER", firstChild(part, "Text").getAttribute("verticalAlign"));
        assertEquals(236, top + height / 2.0, 0.5);
        assertTrue("Text box extends above the quote area", top >= 110);
        assertTrue("Text box extends below the quote area", top + height <= 362);
        assertTrue("Phrase clips: " + phrase, LiteratureGenerator.measuredHeight(
                List.of(new LiteratureGenerator.Run(phrase, true)), size, width * 0.94f) <= height - 6);
    }
    private static void assertAmbientAlpha(Element element, String value) {
        var variants = children(element, "Variant");
        assertEquals(1, variants.size());
        assertEquals("AMBIENT", variants.get(0).getAttribute("mode"));
        assertEquals("alpha", variants.get(0).getAttribute("target"));
        assertEquals(value, variants.get(0).getAttribute("value"));
    }

    private static String resolvedAodColor(Document document, Element font, String optionId) {
        String color = font.getAttribute("color");
        var reference = Pattern.compile("\\[CONFIGURATION\\.aod_mode\\.([0-9]+)]").matcher(color);
        if (!reference.matches()) return color;
        var configurations = document.getElementsByTagName("ColorConfiguration");
        for (int index = 0; index < configurations.getLength(); index++) {
            Element configuration = (Element) configurations.item(index);
            if (!configuration.getAttribute("id").equals("aod_mode")) continue;
            for (Element option : children(configuration, "ColorOption")) {
                if (option.getAttribute("id").equals(optionId)) {
                    return option.getAttribute("colors").split(" ")[Integer.parseInt(reference.group(1))];
                }
            }
        }
        throw new AssertionError("Missing AoD palette option " + optionId);
    }

    @Test public void realDatasetKeepsEveryPassageAndSelectsTheCorrectTimeAcrossTheDay() throws Exception {
        Path source = root.resolve("literature/litclock_annotated.csv");
        List<LiteratureGenerator.Passage> passages = LiteratureGenerator.parse(source);
        var minutes = LiteratureGenerator.byMinute(passages);
        var generated = generate(source);
        assertEquals(passages.size(), generated.result().passageCount());
        assertEquals(minutes.size(), generated.result().coveredMinutes());
        assertEquals(1440 - minutes.size(), generated.result().missingTimes().size());

        for (int minute = 0; minute < 1440; minute++) {
            for (int day : new int[] {1, 2, 31, 365, 366}) {
                Element group = selected(generated.face(), minute, day);
                var choices = minutes.get(minute);
                String expected = choices == null ? "missing_hour_" + minute / 60
                        : "lit_" + choices.get(day % choices.size()).line();
                assertEquals("Minute " + minute + ", day " + day, expected, selectionId(group));
            }
        }
        // Every passage survives generation, and all substring matches preserve the whole text.
        Map<String, Element> textParts = new HashMap<>();
        var allParts = generated.face().getElementsByTagName("PartText");
        int headerParts = 0;
        var headerSlots = generated.face().getElementsByTagName("ComplicationSlot");
        for (int index = 0; index < headerSlots.getLength(); index++) {
            headerParts += ((Element) headerSlots.item(index)).getElementsByTagName("PartText").getLength();
        }
        assertEquals("Awake/full quote fields and one enlarged phrase, plus fallback messages and header",
                passages.size() * 7 + 24 + headerParts + 1, allParts.getLength());
        for (int index = 0, count = allParts.getLength(); index < count; index++) {
            Element part = (Element) allParts.item(index);
            textParts.put(part.getAttribute("name"), part);
        }
        for (var passage : passages) {
            Element body = textParts.get("lit_" + passage.line() + "_quote_body");
            assertEquals(passage.text(), firstChild(body, "Text").getTextContent());
            int top = Integer.parseInt(body.getAttribute("y"));
            int height = Integer.parseInt(body.getAttribute("height"));
            assertTrue("Passage must stay between the header and attribution: " + passage.line(),
                    top >= 110 && top + height <= 362);
            var bodyFonts = body.getElementsByTagName("Font");
            for (int index = 0; index < bodyFonts.getLength(); index++) {
                assertTrue("Richer complications must not reduce the quote's minimum font size",
                        Float.parseFloat(((Element) bodyFonts.item(index)).getAttribute("size")) >= 12);
            }
            assertEquals(passage.title(), textParts.get("lit_" + passage.line() + "_book_title").getElementsByTagName("Font").item(0).getTextContent());
            assertEquals(passage.author(), textParts.get("lit_" + passage.line() + "_book_author").getElementsByTagName("Font").item(0).getTextContent());
            var runs = LiteratureGenerator.runs(passage);
            assertEquals(passage.text(), runs.stream().map(LiteratureGenerator.Run::text).reduce("", String::concat));
            assertTrue(runs.stream().anyMatch(LiteratureGenerator.Run::highlighted));
            String phrase = runs.stream().filter(LiteratureGenerator.Run::highlighted).findFirst().orElseThrow().text();
            Element ambientPhrase = textParts.get("lit_" + passage.line() + "_phrase_ambient");
            assertEquals(phrase, firstChild(ambientPhrase, "Text").getTextContent());
            assertPhraseFitsQuoteArea(ambientPhrase, phrase);
        }
        Set<String> names = new HashSet<>();
        var groups = generated.face().getElementsByTagName("Group");
        for (int index = 0; index < groups.getLength(); index++) {
            assertTrue("Duplicate group name", names.add(((Element) groups.item(index)).getAttribute("name")));
        }
        var parameters = generated.face().getElementsByTagName("Parameter");
        for (int index = 0; index < parameters.getLength(); index++) {
            String expression = ((Element) parameters.item(index)).getAttribute("expression");
            assertFalse("Static literature must not allocate live expression bindings", expression.startsWith("lit_"));
        }
        assertEquals(1, generated.face().getElementsByTagName("WatchFace").getLength());
        assertEquals("52", LiteratureGenerator.find(generated.face().getDocumentElement(), "ComplicationSlot", "header_complication").getAttribute("y"));
    }

    private Path input(String text) throws Exception {
        Path path = temporary.newFile().toPath();
        Files.writeString(path, text, StandardCharsets.UTF_8);
        return path;
    }

    private record Generated(LiteratureGenerator.Result result, Document face) {}

    private Generated generate(Path source) throws Exception {
        Generated generated = generateRaw(source);
        Document face = generated.face();
        expandSharedText(face, LiteratureGenerator.parse(source));
        Element active = LiteratureGenerator.find(face.getDocumentElement(), "Group", "literature_active");
        selectionRoots.put(face, firstChild(active, "Condition"));
        Map<String, Element> roots = new HashMap<>();
        for (String mode : List.of("ambient_phrase", "ambient_full")) {
            Element container = LiteratureGenerator.find(face.getDocumentElement(), "Group", "ambient_quote");
            roots.put(mode, firstChild(container, "Condition"));
        }
        modeRoots.put(face, roots);
        return generated;
    }

    private Generated generateRaw(Path source) throws Exception {
        Path output = temporary.newFolder().toPath();
        var result = LiteratureGenerator.generate(source, root.resolve("watchface/src/main/watchface-template.xml"),
                output, output.resolve("generation.json"));
        Document face = LiteratureGenerator.readXml(Files.readString(output.resolve("raw/watchface.xml")));
        var inlineImages = face.getElementsByTagName("InlineImage");
        for (int index = 0; index < inlineImages.getLength(); index++) {
            String resource = ((Element) inlineImages.item(index)).getAttribute("resource");
            assertTrue("Inline battery images must resolve to generated bitmap resources: " + resource,
                    Files.isRegularFile(output.resolve("drawable/" + resource + ".png")));
        }
        assertFalse(Files.exists(output.resolve("values/literature.xml")));
        if (result.passageCount() > 1000) {
            assertTrue("Shared fields must substantially reduce renderer scene objects",
                    face.getElementsByTagName("PartText").getLength() < result.passageCount() * 3);
        }
        return new Generated(result, face);
    }

    /** Project shared runtime lookups into the selected rows so the existing layout checks apply. */
    private static void expandSharedText(Document face, List<LiteratureGenerator.Passage> passages) throws Exception {
        Map<String, Element> bodies = new HashMap<>();
        var parts = face.getElementsByTagName("PartText");
        for (int index = 0; index < parts.getLength(); index++) {
            Element part = (Element) parts.item(index);
            if (part.getAttribute("name").contains("_quote_body")) bodies.put(part.getAttribute("name"), part);
        }
        var minutes = LiteratureGenerator.byMinute(passages);
        for (String mode : List.of("literature_active", "ambient_quote")) {
            Element container = LiteratureGenerator.find(face.getDocumentElement(), "Group", mode);
            var hours = children(firstChild(container, "Condition"), "Compare");
            List<SharedAuthor> authors = sharedAuthors(container);
            String suffix = mode.equals("literature_active") ? "" : "_ambient";
            for (List<LiteratureGenerator.Passage> choices : minutes.values()) {
                for (int day = 0; day < choices.size(); day++) {
                    var passage = choices.get(day);
                    Element body = bodies.get("lit_" + passage.line() + "_quote_body" + suffix);
                    for (Element shared : children(hours.get(passage.minute() / 60), "PartText")) {
                        Element parameter = (Element) shared.getElementsByTagName("Parameter").item(0);
                        String value = new TextLookup(parameter.getAttribute("expression"), passage.minute() % 60, day).read();
                        if (value.isEmpty()) continue;
                        String role = shared.getAttribute("name").replaceFirst("shared_hour_[0-9]+(?:_ambient)?_[0-9]+_", "");
                        Element copy = (Element) shared.cloneNode(true);
                        copy.setAttribute("name", "lit_" + passage.line() + "_" + role + suffix);
                        copy.getElementsByTagName("Font").item(0).setTextContent(value);
                        body.getParentNode().appendChild(copy);
                    }
                    int authorCount = 0;
                    for (SharedAuthor author : authors) {
                        if (!author.selection().matches(passage.minute(), day)) continue;
                        assertEquals("Author conditions must not overlap", 0, authorCount++);
                        Element copy = (Element) author.part().cloneNode(true);
                        copy.setAttribute("name", "lit_" + passage.line() + "_book_author" + suffix);
                        assertEquals("Author must match its selected quote", passage.author(), copy.getTextContent());
                        body.getParentNode().appendChild(copy);
                    }
                }
            }
            for (Element hour : hours) {
                for (Element shared : children(hour, "PartText")) hour.removeChild(shared);
            }
            for (SharedAuthor author : authors) {
                Node condition = author.part().getParentNode().getParentNode();
                if (condition.getParentNode() == container) container.removeChild(condition);
            }
        }
    }

    private interface Selection { boolean matches(int minute, int day); }
    private record SharedAuthor(Element part, Selection selection) {}

    private static List<SharedAuthor> sharedAuthors(Element container) {
        List<SharedAuthor> authors = new ArrayList<>();
        for (Element condition : children(container, "Condition")) {
            Map<String, String> expressions = new HashMap<>();
            for (Element expression : children(firstChild(condition, "Expressions"), "Expression")) {
                expressions.put(expression.getAttribute("name"), expression.getTextContent());
            }
            for (Element compare : children(condition, "Compare")) {
                for (Element part : children(compare, "PartText")) {
                    if (!part.getAttribute("name").startsWith("shared_author_")) continue;
                    assertEquals("Authors must remain literal", 0, part.getElementsByTagName("Parameter").getLength());
                    authors.add(new SharedAuthor(part, new NumericCondition(expressions.get(compare.getAttribute("expression"))).read()));
                }
            }
        }
        return authors;
    }

    /** Independently evaluate numeric conditions without interpreting strings as expressions. */
    private static final class NumericCondition {
        private final String expression;
        private int position;

        NumericCondition(String expression) { this.expression = expression; }

        Selection read() {
            Selection selection = or();
            assertEquals("Entire author condition must be evaluated", expression.length(), position);
            return selection;
        }

        private Selection or() {
            Selection selection = and();
            while (take("||")) {
                Selection left = selection;
                Selection right = and();
                selection = (minute, day) -> left.matches(minute, day) || right.matches(minute, day);
            }
            return selection;
        }

        private Selection and() {
            Selection selection = atom();
            while (take("&&")) {
                Selection left = selection;
                Selection right = atom();
                selection = (minute, day) -> left.matches(minute, day) && right.matches(minute, day);
            }
            return selection;
        }

        private Selection atom() {
            if (take("(")) {
                Selection selection = or();
                assertTrue(take(")"));
                return selection;
            }
            var source = Pattern.compile("\\[(HOUR_0_23|MINUTE|DAY_OF_YEAR)](?: % ([0-9]+))? == ([0-9]+)")
                    .matcher(expression).region(position, expression.length());
            assertTrue(expression.substring(position), source.lookingAt());
            String field = source.group(1);
            int modulus = source.group(2) == null ? Integer.MAX_VALUE : Integer.parseInt(source.group(2));
            int expected = Integer.parseInt(source.group(3));
            position = source.end();
            return (minute, day) -> (field.equals("DAY_OF_YEAR") ? day : field.equals("MINUTE") ? minute % 60 : minute / 60)
                    % modulus == expected;
        }

        private boolean take(String token) {
            while (position < expression.length() && Character.isWhitespace(expression.charAt(position))) position++;
            if (!expression.startsWith(token, position)) return false;
            position += token.length();
            while (position < expression.length() && Character.isWhitespace(expression.charAt(position))) position++;
            return true;
        }
    }

    /** Evaluate the generated string/ternary grammar independently of the generator. */
    private static final class TextLookup {
        private final String expression;
        private final int minute;
        private final int day;
        private int position;

        TextLookup(String expression, int minute, int day) {
            this.expression = expression;
            this.minute = minute;
            this.day = day;
        }

        String read() {
            whitespace();
            if (expression.charAt(position) == '"') {
                position++;
                StringBuilder value = new StringBuilder();
                while (expression.charAt(position) != '"') {
                    char next = expression.charAt(position++);
                    if (next == '\\') {
                        next = expression.charAt(position++);
                        next = switch (next) { case 'n' -> '\n'; case 'r' -> '\r'; case 't' -> '\t'; default -> next; };
                    }
                    value.append(next);
                }
                position++;
                return value.toString();
            }
            expect("(");
            int selector;
            if (expression.startsWith("[MINUTE]", position)) {
                expect("[MINUTE]");
                selector = minute;
            } else {
                expect("([DAY_OF_YEAR] %");
                selector = day % number();
                expect(")");
            }
            expect("<");
            int boundary = number();
            expect("?");
            String left = read();
            expect(":");
            String right = read();
            expect(")");
            return selector < boundary ? left : right;
        }

        private void whitespace() { while (position < expression.length() && Character.isWhitespace(expression.charAt(position))) position++; }
        private void expect(String token) {
            whitespace();
            assertTrue("Expected " + token + " at " + position, expression.startsWith(token, position));
            position += token.length();
            whitespace();
        }
        private int number() {
            whitespace();
            int start = position;
            while (position < expression.length() && Character.isDigit(expression.charAt(position))) position++;
            return Integer.parseInt(expression.substring(start, position));
        }
    }

    /** Evaluate the small generated selection grammar, including its Default branches. */
    private Element selected(Document face, int minuteOfDay, int day) throws Exception {
        return select(selectionRoots.get(face), minuteOfDay, day);
    }

    private Element selectedMode(Document face, String mode, int minuteOfDay, int day) throws Exception {
        return select(modeRoots.get(face).get(mode), minuteOfDay, day);
    }

    private Element select(Element condition, int minuteOfDay, int day) throws Exception {
        Map<String, Boolean> values = new HashMap<>();
        for (Element expression : children(firstChild(condition, "Expressions"), "Expression")) {
            String value = expression.getTextContent();
            var equal = Pattern.compile("\\[(HOUR_0_23|MINUTE)] == ([0-9]+)").matcher(value);
            var rotation = Pattern.compile("\\[DAY_OF_YEAR] % ([0-9]+) == ([0-9]+)").matcher(value);
            boolean matches;
            if (equal.matches()) {
                int actual = equal.group(1).equals("HOUR_0_23") ? minuteOfDay / 60 : minuteOfDay % 60;
                matches = actual == Integer.parseInt(equal.group(2));
            } else {
                assertTrue(value, rotation.matches());
                matches = day % Integer.parseInt(rotation.group(1)) == Integer.parseInt(rotation.group(2));
            }
            values.put(expression.getAttribute("name"), matches);
        }
        Element selected = null;
        for (Element compare : children(condition, "Compare")) {
            if (values.get(compare.getAttribute("expression"))) {
                assertNull("More than one matching branch", selected);
                Element content = firstElement(compare);
                selected = content.getTagName().equals("PartText") ? compare : content;
            }
        }
        if (selected == null) selected = firstElement(firstChild(condition, "Default"));
        return selected.getTagName().equals("Condition") ? select(selected, minuteOfDay, day) : selected;
    }

    private static String selectionId(Element selection) {
        if (selection.getTagName().equals("Group")) return selection.getAttribute("name");
        return firstChild(selection, "PartText").getAttribute("name").replaceFirst("_quote_body.*$", "");
    }
    private static List<Element> children(Element parent, String tag) {
        var result = new java.util.ArrayList<Element>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element && ((Element) child).getTagName().equals(tag)) result.add((Element) child);
        }
        return result;
    }

    private static Element firstChild(Element parent, String tag) { return children(parent, tag).get(0); }
    private static Element firstElement(Element parent) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element) return (Element) child;
        }
        throw new AssertionError("Missing child element");
    }
}
