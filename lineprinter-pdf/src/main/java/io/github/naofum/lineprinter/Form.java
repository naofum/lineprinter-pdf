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

import io.github.naofum.thinreports.TRGenerator;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The preprinted background of every page, like the paper loaded in a line printer: plain
 * paper, the built-in green bar continuous form, or a Thinreports layout ({@code .tlf}), for
 * example a company form designed in the Thinreports Editor.
 *
 * <p>The form is drawn once with thinreports-java and reused on every page, so its values are
 * static.
 */
public final class Form {

    /** Light green of the bars. */
    private static final String BAR_COLOR = "#dcefdc";
    private static final String HOLE_COLOR = "#ffffff";
    private static final String HOLE_BORDER = "#b0b0b0";
    private static final float HOLE_RADIUS = 0.08f * PrintFormat.INCH;
    private static final float HOLE_MARGIN = 0.25f * PrintFormat.INCH;
    private static final float HOLE_SPACING = 0.5f * PrintFormat.INCH;
    private static final int BAR_LINES = 3;

    private final JSONObject layout;
    private final Map<String, Object> values;

    private Form(JSONObject layout, Map<String, Object> values) {
        this.layout = layout;
        this.values = values;
    }

    /**
     * Plain paper: no background.
     *
     * @return the form
     */
    public static Form plain() {
        return new Form(null, Map.of());
    }

    /**
     * The green bar continuous form for a print format: light green bars every three lines
     * across the print area, and tractor feed holes along both edges.
     *
     * @param format the print format
     * @return the form
     */
    public static Form greenBar(PrintFormat format) {
        JSONArray items = new JSONArray();
        float barWidth = format.columns() * format.columnPitch() + format.columnPitch();
        float barLeft = format.left() - format.columnPitch() / 2;
        for (int line = 0; line < format.lines(); line += 2 * BAR_LINES) {
            int count = Math.min(BAR_LINES, format.lines() - line);
            items.put(rect(barLeft, format.top() + line * format.linePitch(), barWidth,
                    count * format.linePitch()));
        }
        for (float y = HOLE_SPACING / 2; y < format.paperHeight(); y += HOLE_SPACING) {
            items.put(hole(HOLE_MARGIN, y));
            items.put(hole(format.paperWidth() - HOLE_MARGIN, y));
        }
        return new Form(layout(format, items), Map.of());
    }

    /**
     * A Thinreports layout. Its paper size should match the print format; elements with an id
     * are filled from {@code values}.
     *
     * @param tlf the layout file
     * @param values values of the layout's elements, such as a form title
     * @return the form
     * @throws IOException when the file cannot be read
     */
    public static Form thinreports(Path tlf, Map<String, Object> values) throws IOException {
        return new Form(new JSONObject(Files.readString(tlf, StandardCharsets.UTF_8)), new HashMap<>(values));
    }

    /**
     * A Thinreports layout read from a stream.
     *
     * @param tlf the layout
     * @param values values of the layout's elements
     * @return the form
     * @throws IOException when the stream cannot be read
     */
    public static Form thinreports(InputStream tlf, Map<String, Object> values) throws IOException {
        return new Form(new JSONObject(new String(tlf.readAllBytes(), StandardCharsets.UTF_8)),
                new HashMap<>(values));
    }

    /**
     * Whether the form draws anything.
     *
     * @return false for plain paper
     */
    public boolean isPlain() {
        return layout == null;
    }

    /**
     * The layout, for tests and tools.
     *
     * @return the Thinreports layout, or {@code null} for plain paper
     */
    public JSONObject layout() {
        return layout;
    }

    /**
     * Renders the form as a one-page PDF.
     *
     * @return the PDF, or {@code null} for plain paper
     * @throws IOException when thinreports-java cannot render the layout
     */
    byte[] render() throws IOException {
        if (layout == null) {
            return null;
        }
        TRGenerator generator = new TRGenerator();
        try {
            generator.newDocument(layout, values);
            return generator.toByteArray();
        } finally {
            generator.close();
        }
    }

    private static JSONObject layout(PrintFormat format, JSONArray items) {
        JSONObject report = new JSONObject()
                .put("paper-type", "user")
                .put("width", format.paperWidth())
                .put("height", format.paperHeight())
                .put("orientation", format.paperWidth() > format.paperHeight() ? "landscape" : "portrait")
                .put("margin", new JSONArray().put(0).put(0).put(0).put(0));
        return new JSONObject()
                .put("version", "0.9.0")
                .put("title", "Line printer form")
                .put("report", report)
                .put("items", items);
    }

    private static JSONObject rect(float x, float y, float width, float height) {
        return new JSONObject()
                .put("id", "").put("type", "rect").put("display", true)
                .put("x", x).put("y", y).put("width", width).put("height", height)
                .put("style", new JSONObject().put("fill-color", BAR_COLOR).put("border-width", 0));
    }

    private static JSONObject hole(float cx, float cy) {
        return new JSONObject()
                .put("id", "").put("type", "ellipse").put("display", true)
                .put("cx", cx).put("cy", cy).put("rx", HOLE_RADIUS).put("ry", HOLE_RADIUS)
                .put("style", new JSONObject().put("fill-color", HOLE_COLOR).put("border-color", HOLE_BORDER)
                        .put("border-width", 0.5));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Form form && Objects.equals(String.valueOf(layout), String.valueOf(form.layout));
    }

    @Override
    public int hashCode() {
        return String.valueOf(layout).hashCode();
    }
}
