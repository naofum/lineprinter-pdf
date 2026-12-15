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

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.multipdf.LayerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Prints text lines onto the pages of a PDF document as a line printer would: every character
 * in a fixed grid of print positions, with carriage control, on a preprinted {@link Form}.
 *
 * <p>Pages are written to a temporary file cache as they are completed, so large listings do
 * not have to fit in memory. Call {@link #close()} to write the document.
 *
 * <pre>{@code
 * try (LinePrinter printer = LinePrinter.builder()
 *         .carriageControl(CarriageControl.ASA)
 *         .build(Files.newOutputStream(Path.of("listing.pdf")))) {
 *     printer.printAll(reader);
 * }
 * }</pre>
 */
public final class LinePrinter implements Closeable {

    private static final int TAB = 8;
    /** Baseline position from the bottom of a line, as a fraction of the line pitch. */
    private static final float BASELINE = 0.24f;

    private final PrintFormat format;
    private final CarriageControl carriageControl;
    private final OutputStream out;
    private final PDDocument document;
    private final PDDocument formDocument;
    private final PDFormXObject formObject;
    private final List<FontInfo> fonts = new ArrayList<>();
    private final Map<Integer, FontInfo> fontByCodePoint = new HashMap<>();
    private final FontInfo replacement;

    private PDPageContentStream page;
    private int pages;
    /** Whether a new page has been requested but not created because nothing was printed on it. */
    private boolean pending;
    private int line;
    private boolean closed;

    private LinePrinter(Builder builder, OutputStream out) throws IOException {
        this.format = builder.format;
        this.carriageControl = builder.carriageControl;
        this.out = out;
        this.document = new PDDocument(IOUtils.createTempFileOnlyStreamCache());
        try {
            replacement = new FontInfo(new PDType1Font(Standard14Fonts.FontName.COURIER), format);
            fonts.add(replacement);
            for (Path font : builder.fonts) {
                fonts.add(new FontInfo(PDType0Font.load(document, font.toFile()), format));
            }
            byte[] form = builder.form.render();
            if (form == null) {
                formDocument = null;
                formObject = null;
            } else {
                formDocument = Loader.loadPDF(form);
                formObject = new LayerUtility(document).importPageAsForm(formDocument, 0);
            }
        } catch (IOException | RuntimeException e) {
            document.close();
            throw e;
        }
    }

    /**
     * A builder with the defaults: the {@link PrintFormat#continuousForm() continuous form}
     * format, the {@link Form#greenBar green bar} form, no carriage control, and Courier.
     *
     * @return the builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Prints one line. With {@link CarriageControl#ASA}, its first character is the carriage
     * control character and is not printed.
     *
     * @param text the line, without a line terminator
     * @throws IOException when the page cannot be written
     */
    public void print(String text) throws IOException {
        if (closed) {
            throw new IOException("The printer is closed");
        }
        if (carriageControl == CarriageControl.ASA) {
            char control = text.isEmpty() ? ' ' : text.charAt(0);
            advance(control);
            draw(text.isEmpty() ? "" : text.substring(1));
            return;
        }
        int start = 0;
        while (true) {
            int feed = text.indexOf('\f', start);
            String part = feed < 0 ? text.substring(start) : text.substring(start, feed);
            if (!part.isEmpty() || feed < 0 && start == 0) {
                skip(1);
                draw(part);
            }
            if (feed < 0) {
                return;
            }
            newPage(0);
            start = feed + 1;
        }
    }

    /**
     * Prints every line of a reader.
     *
     * @param reader the lines
     * @throws IOException when the lines cannot be read or the pages cannot be written
     */
    public void printAll(BufferedReader reader) throws IOException {
        try {
            reader.lines().forEachOrdered(text -> {
                try {
                    print(text);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    /**
     * Ends the current page, like a form feed: the next line is printed on a new page, at the
     * line of channel 1 with {@link CarriageControl#ASA}. Nothing happens before the first line,
     * and a page is created only when a line is printed on it.
     *
     * @throws IOException when the page cannot be written
     */
    public void eject() throws IOException {
        if (pages > 0 && !pending) {
            newPage(carriageControl == CarriageControl.ASA ? format.channelLine(1) : 0);
        }
    }

    /**
     * The number of pages printed so far.
     *
     * @return the pages
     */
    public int pages() {
        return pages;
    }

    /**
     * Finishes the last page, writes the document to the output stream, and closes both. A
     * document without any line has one blank page.
     *
     * @throws IOException when the document cannot be written
     */
    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        try (out; document; Closeable ignored = formDocument) {
            if (pages == 0) {
                createPage();
            }
            if (page != null) {
                page.close();
            }
            document.save(out);
        }
    }

    private void advance(char control) throws IOException {
        switch (control) {
            case '+' -> {
                if (!started()) {
                    skip(1);
                }
            }
            case '0' -> skip(2);
            case '-' -> skip(3);
            case '1' -> toChannel(1);
            case '2', '3', '4', '5', '6', '7', '8', '9' -> toChannel(control - '0');
            case 'A', 'B', 'C' -> toChannel(control - 'A' + 10);
            default -> skip(1);
        }
    }

    /** Moves down {@code count} lines, continuing on a new page after the last line. */
    private void skip(int count) throws IOException {
        if (!started()) {
            newPage(count);
            return;
        }
        line += count;
        if (line > format.lines()) {
            newPage(format.channelLine(1) + line - format.lines() - 1);
        }
    }

    /** Skips to the line of a channel, on the next page when that line has passed. */
    private void toChannel(int channel) throws IOException {
        int target = format.channelLine(channel);
        if (target == 0) {
            skip(1);
        } else if (!started() || target <= line) {
            newPage(target);
        } else {
            line = target;
        }
    }

    private boolean started() {
        return pages > 0 || pending;
    }

    /** Ends the current page; the next page starts at {@code firstLine} (0 before the first line). */
    private void newPage(int firstLine) throws IOException {
        if (page != null) {
            page.close();
            page = null;
        }
        pending = true;
        line = Math.max(0, Math.min(firstLine, format.lines()));
    }

    private void createPage() throws IOException {
        PDPage pdPage = new PDPage(new PDRectangle(format.paperWidth(), format.paperHeight()));
        document.addPage(pdPage);
        page = new PDPageContentStream(document, pdPage);
        pages++;
        pending = false;
        line = Math.max(1, line);
        if (formObject != null) {
            page.drawForm(formObject);
        }
    }

    private void draw(String text) throws IOException {
        if (page == null) {
            createPage();
        }
        List<Cell> cells = layout(text);
        float baseline = format.paperHeight() - format.top() - line * format.linePitch()
                + BASELINE * format.linePitch();
        int index = 0;
        while (index < cells.size()) {
            Cell first = cells.get(index);
            int end = index + 1;
            while (end < cells.size() && cells.get(end).font == first.font
                    && cells.get(end).column == cells.get(end - 1).column + cells.get(end - 1).width) {
                end++;
            }
            drawRun(cells.subList(index, end), baseline);
            index = end;
        }
    }

    private void drawRun(List<Cell> run, float baseline) throws IOException {
        FontInfo font = run.get(0).font;
        float size = font.size;
        List<Object> parts = new ArrayList<>();
        float pending = 0;
        for (Cell cell : run) {
            float glyph = font.font.getStringWidth(cell.text) * size / 1000;
            float slack = cell.width * format.columnPitch() - glyph;
            pending += slack / 2;
            if (pending != 0) {
                parts.add(-pending * 1000 / size);
            }
            parts.add(cell.text);
            pending = slack / 2;
        }
        page.beginText();
        page.setFont(font.font, size);
        page.newLineAtOffset(format.left() + run.get(0).column * format.columnPitch(), baseline);
        page.showTextWithPositioning(parts.toArray());
        page.endText();
    }

    /** Places the printable characters of a line on print positions. */
    private List<Cell> layout(String text) {
        List<Cell> cells = new ArrayList<>();
        int column = 0;
        for (int index = 0; index < text.length() && column < format.columns(); ) {
            int codePoint = text.codePointAt(index);
            index += Character.charCount(codePoint);
            if (codePoint == '\t') {
                column = (column / TAB + 1) * TAB;
                continue;
            }
            if (codePoint == ' ' || Character.isISOControl(codePoint)) {
                column += codePoint == ' ' ? 1 : 0;
                continue;
            }
            int width = CellWidth.of(codePoint);
            if (column + width > format.columns()) {
                break;
            }
            FontInfo font = fontFor(codePoint);
            String glyph = font == null ? "?" : Character.toString(codePoint);
            if (width == 0 && !cells.isEmpty() && font == cells.get(cells.size() - 1).font) {
                Cell last = cells.get(cells.size() - 1);
                cells.set(cells.size() - 1, new Cell(last.column, last.width, last.text + glyph, last.font));
                continue;
            }
            cells.add(new Cell(column, Math.max(1, width), glyph, font == null ? replacement : font));
            column += Math.max(1, width);
        }
        return cells;
    }

    /** The first font with a glyph for the code point, or {@code null}. */
    private FontInfo fontFor(int codePoint) {
        return fontByCodePoint.computeIfAbsent(codePoint, key -> {
            String text = Character.toString(key);
            for (FontInfo font : fonts) {
                try {
                    font.font.encode(text);
                    if (font.font.getStringWidth(text) > 0 || CellWidth.of(key) == 0) {
                        return font;
                    }
                } catch (IOException | IllegalArgumentException e) {
                    // Not in this font; try the next one.
                }
            }
            return null;
        });
    }

    private record Cell(int column, int width, String text, FontInfo font) {
    }

    /** A font and the size at which its narrow characters fill a print position. */
    private static final class FontInfo {
        private final PDFont font;
        private final float size;

        FontInfo(PDFont font, PrintFormat format) throws IOException {
            this.font = font;
            float advance;
            try {
                advance = font.getStringWidth("0") / 1000;
            } catch (IllegalArgumentException e) {
                advance = 0.6f;
            }
            if (advance <= 0) {
                advance = 0.6f;
            }
            this.size = Math.min(format.columnPitch() / advance, format.linePitch());
        }
    }

    /** Options of a {@link LinePrinter}. */
    public static final class Builder {
        private PrintFormat format = PrintFormat.continuousForm();
        private Form form;
        private CarriageControl carriageControl = CarriageControl.NONE;
        private final List<Path> fonts = new ArrayList<>();

        private Builder() {
        }

        /**
         * The page geometry.
         *
         * @param newFormat the format; by default {@link PrintFormat#continuousForm()}
         * @return this builder
         */
        public Builder format(PrintFormat newFormat) {
            this.format = Objects.requireNonNull(newFormat, "format");
            return this;
        }

        /**
         * The background of every page.
         *
         * @param newForm the form; by default the {@link Form#greenBar green bar} form of the
         *     format
         * @return this builder
         */
        public Builder form(Form newForm) {
            this.form = Objects.requireNonNull(newForm, "form");
            return this;
        }

        /**
         * How the first character of each line controls the paper.
         *
         * @param newCarriageControl the carriage control; by default {@link CarriageControl#NONE}
         * @return this builder
         */
        public Builder carriageControl(CarriageControl newCarriageControl) {
            this.carriageControl = Objects.requireNonNull(newCarriageControl, "carriageControl");
            return this;
        }

        /**
         * Adds a TrueType or OpenType font, embedded as a subset. Each character is printed in
         * Courier when Courier has it, else with the first added font that has it; characters in
         * none of them print as {@code ?}. Add a Japanese font, such as IPA Gothic, to print
         * Japanese text.
         *
         * @param font the font file
         * @return this builder
         */
        public Builder font(Path font) {
            fonts.add(Objects.requireNonNull(font, "font"));
            return this;
        }

        /**
         * Creates the printer.
         *
         * @param out where {@link LinePrinter#close()} writes the PDF document; closed with the
         *     printer
         * @return the printer
         * @throws IOException when a font or the form cannot be loaded
         */
        public LinePrinter build(OutputStream out) throws IOException {
            Objects.requireNonNull(out, "out");
            if (form == null) {
                form = Form.greenBar(format);
            }
            return new LinePrinter(this, out);
        }
    }
}
