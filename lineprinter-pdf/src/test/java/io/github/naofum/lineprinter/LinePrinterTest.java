/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.naofum.lineprinter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

class LinePrinterTest {

    /** A Japanese font shipped with the tests of thinreports-java, when it is checked out next to this project. */
    private static final Path IPA_GOTHIC = Path.of("../../thinreports-java/src/test/resources/ipag.ttf");

    private static final PrintFormat SMALL = PrintFormat.of(80 * 7.2f, 20 * 12f, 80, 20, 7.2f, 12f)
            .withChannels(Map.of(1, 3, 2, 10, 12, 15));

    @Test
    void asaControlCharactersSpaceLinesAndStartPages() throws IOException {
        byte[] pdf = print(LinePrinter.builder().format(SMALL).carriageControl(CarriageControl.ASA),
                "1TITLE", " A", "0B", "-C", "+D", "1NEXT", "2Q", "CW", "1", " LAST");

        List<Glyph> glyphs = glyphs(pdf);
        assertThat(pages(pdf)).isEqualTo(3);
        assertThat(lineOf(glyphs, 'T', 1)).isEqualTo(3);
        assertThat(lineOf(glyphs, 'A', 1)).isEqualTo(4);
        assertThat(lineOf(glyphs, 'B', 1)).isEqualTo(6);
        assertThat(lineOf(glyphs, 'C', 1)).isEqualTo(9);
        assertThat(lineOf(glyphs, 'D', 1)).isEqualTo(9);
        assertThat(lineOf(glyphs, 'N', 2)).isEqualTo(3);
        assertThat(lineOf(glyphs, 'Q', 2)).isEqualTo(10);
        assertThat(lineOf(glyphs, 'W', 2)).isEqualTo(15);
        assertThat(lineOf(glyphs, 'L', 3)).isEqualTo(4);
    }

    @Test
    void channelThatHasPassedSkipsToTheNextPage() throws IOException {
        byte[] pdf = print(LinePrinter.builder().format(SMALL).carriageControl(CarriageControl.ASA),
                "2A", "2B", "9C");

        List<Glyph> glyphs = glyphs(pdf);
        assertThat(pages(pdf)).isEqualTo(2);
        assertThat(lineOf(glyphs, 'A', 1)).isEqualTo(10);
        assertThat(lineOf(glyphs, 'B', 2)).isEqualTo(10);
        assertThat(lineOf(glyphs, 'C', 2)).isEqualTo(11);
    }

    @Test
    void linesWithoutControlContinueOnTheNextPageAndFormFeedsStartPages() throws IOException {
        List<String> lines = new ArrayList<>();
        for (int index = 1; index <= 25; index++) {
            lines.add("L" + index);
        }
        lines.add("\fX\fY");
        lines.add("\f");
        byte[] pdf = print(LinePrinter.builder().format(SMALL), lines.toArray(String[]::new));

        assertThat(pages(pdf)).isEqualTo(4);
        assertThat(text(pdf, 2).strip()).isEqualTo(String.join("\n", lines.subList(20, 25)).replace("\n",
                System.lineSeparator()));
        assertThat(text(pdf, 3).strip()).isEqualTo("X");
        assertThat(text(pdf, 4).strip()).isEqualTo("Y");
    }

    @Test
    void charactersSitOnTheGrid() throws IOException {
        byte[] pdf = print(LinePrinter.builder().format(PrintFormat.continuousForm()).form(Form.plain()),
                "", "", "\tX", "123456789012345678901234567890");

        List<Glyph> glyphs = glyphs(pdf);
        PrintFormat format = PrintFormat.continuousForm();
        Glyph x = glyphs.stream().filter(g -> g.text.equals("X")).findFirst().orElseThrow();
        assertThat(x.x).isCloseTo(format.left() + 8 * 7.2f, within(0.5f));
        assertThat(x.line(format)).isEqualTo(3);
        Glyph last = glyphs.get(glyphs.size() - 1);
        assertThat(last.x).isCloseTo(format.left() + 29 * 7.2f, within(0.5f));
    }

    @Test
    void longLinesAreTruncatedAndUnknownCharactersPrintAsQuestionMarks() throws IOException {
        byte[] pdf = print(LinePrinter.builder().format(SMALL).form(Form.plain()),
                "A".repeat(79) + "BC", "x\u4E00y");

        String[] lines = text(pdf, 1).strip().split("\\R");
        assertThat(lines[0]).isEqualTo("A".repeat(79) + "B");
        assertThat(lines[1]).isEqualTo("x ? y");
    }

    @Test
    void japaneseUsesTheAddedFontAndTwoColumns() throws IOException {
        assumeTrue(Files.isRegularFile(IPA_GOTHIC), "IPA Gothic is not available");
        byte[] pdf = print(LinePrinter.builder().format(SMALL).font(IPA_GOTHIC),
                "\u5408\u8A08 TOTAL", "\uFF71\uFF72AB");

        List<Glyph> glyphs = glyphs(pdf);
        assertThat(text(pdf, 1)).contains("\u5408\u8A08").contains("TOTAL");
        Glyph total = glyphs.stream().filter(g -> g.text.equals("T")).findFirst().orElseThrow();
        assertThat(total.x).isCloseTo(SMALL.left() + 5 * 7.2f, within(1f));
        Glyph b = glyphs.stream().filter(g -> g.text.equals("B")).findFirst().orElseThrow();
        assertThat(b.x).isCloseTo(SMALL.left() + 3 * 7.2f, within(1f));
    }

    @Test
    void ejectStartsANewPageOnlyWhenSomethingFollows() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (LinePrinter printer = LinePrinter.builder().format(SMALL).carriageControl(CarriageControl.ASA)
                .build(out)) {
            printer.eject();
            printer.print(" A");
            printer.eject();
            printer.print("1B");
            printer.eject();
            assertThat(printer.pages()).isEqualTo(2);
        }
        assertThat(pages(out.toByteArray())).isEqualTo(2);
        assertThat(lineOf(glyphs(out.toByteArray()), 'B', 2)).isEqualTo(3);
    }

    @Test
    void emptyInputGivesOneBlankPage() throws IOException {
        assertThat(pages(print(LinePrinter.builder()))).isEqualTo(1);
    }

    @Test
    void greenBarFormIsDrawnOnEveryPage() throws IOException {
        byte[] pdf = print(LinePrinter.builder().carriageControl(CarriageControl.ASA), "1A", "1B");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(2);
            assertThat(document.getPage(0).getMediaBox().getWidth()).isCloseTo(1080f, within(0.01f));
            assertThat(document.getPage(0).getMediaBox().getHeight()).isCloseTo(792f, within(0.01f));
            for (int index = 0; index < 2; index++) {
                assertThat(document.getPage(index).getResources().getXObjectNames()).hasSize(1);
            }
        }
    }

    static byte[] print(LinePrinter.Builder builder, String... lines) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (LinePrinter printer = builder.build(out)) {
            for (String line : lines) {
                printer.print(line);
            }
        }
        return out.toByteArray();
    }

    static int pages(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    static String text(byte[] pdf, int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            return stripper.getText(document);
        }
    }

    private static List<Glyph> glyphs(byte[] pdf) throws IOException {
        List<Glyph> glyphs = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    glyphs.add(new Glyph(getCurrentPageNo(), text.getUnicode(), text.getXDirAdj(),
                            text.getYDirAdj()));
                }
            };
            stripper.getText(document);
        }
        return glyphs;
    }

    private static int lineOf(List<Glyph> glyphs, char character, int page) {
        return glyphs.stream().filter(g -> g.page == page && g.text.equals(String.valueOf(character)))
                .findFirst().orElseThrow(() -> new AssertionError(character + " not on page " + page))
                .line(SMALL);
    }

    /** A printed character; {@code y} is the baseline measured from the top of the page. */
    private record Glyph(int page, String text, float x, float y) {
        int line(PrintFormat format) {
            return (int) Math.ceil((y - format.top()) / format.linePitch());
        }
    }
}
