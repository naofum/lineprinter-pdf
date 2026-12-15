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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The options of the {@code lp2pdf} command, parsed from names and values, for the command and
 * for tools that offer the same options, such as an output writer.
 *
 * <table>
 * <caption>Options</caption>
 * <tr><th>Name</th><th>Value</th></tr>
 * <tr><td>{@code cc}</td><td>{@code asa} or {@code none}; default {@code asa} for a record format
 *     ending in {@code A}, else {@code none}</td></tr>
 * <tr><td>{@code paper}</td><td>a {@link PrintFormat#paperSize paper size}; default
 *     {@code 15x11in}</td></tr>
 * <tr><td>{@code columns}, {@code lines}</td><td>print positions and lines per page; default 132
 *     and 66</td></tr>
 * <tr><td>{@code cpi}, {@code lpi}</td><td>characters and lines per inch; default 10 and 6, or
 *     what fits on the paper inside a quarter-inch margin</td></tr>
 * <tr><td>{@code channels}</td><td>carriage control channels {@code CH:LINE,...}</td></tr>
 * <tr><td>{@code form}</td><td>{@code greenbar} (default), {@code plain}, or a Thinreports
 *     layout file</td></tr>
 * <tr><td>{@code font}</td><td>font files; several values add fallback fonts</td></tr>
 * <tr><td>{@code encoding}</td><td>the charset of the input; default UTF-8</td></tr>
 * <tr><td>{@code copies}</td><td>the number of copies; default 1</td></tr>
 * <tr><td>{@code recfm}, {@code lrecl}</td><td>the {@link Records record format} and length of
 *     the input; default text lines</td></tr>
 * </table>
 *
 * @param format the page geometry
 * @param form the background
 * @param carriageControl the carriage control
 * @param fonts the added fonts
 * @param encoding the charset of the input
 * @param copies the number of copies
 * @param recordFormat the record format: {@code TEXT}, {@code F}, {@code FB}, {@code V},
 *     {@code VB}, with an optional {@code A}
 * @param recordLength the record length of fixed-length records, else 0
 */
public record PrintOptions(
        PrintFormat format,
        Form form,
        CarriageControl carriageControl,
        List<Path> fonts,
        Charset encoding,
        int copies,
        String recordFormat,
        int recordLength) {

    /** The option names. */
    public static final Set<String> NAMES = Set.of("cc", "paper", "columns", "lines", "cpi", "lpi",
            "channels", "form", "font", "encoding", "copies", "recfm", "lrecl");

    private static final float STANDARD_MARGIN = 0.25f * PrintFormat.INCH;

    /** Copies the fonts. */
    public PrintOptions {
        fonts = List.copyOf(fonts);
    }

    /**
     * Parses options. The last value of an option counts, except for {@code font}.
     *
     * @param options the values by option name
     * @param directory the directory that relative file names are resolved against
     * @return the options
     * @throws IOException when the form cannot be read
     * @throws IllegalArgumentException when an option is unknown or invalid
     */
    public static PrintOptions parse(Map<String, List<String>> options, Path directory) throws IOException {
        for (String name : options.keySet()) {
            if (!NAMES.contains(name)) {
                throw new IllegalArgumentException("Unknown option " + name);
            }
        }
        String recfm = last(options, "recfm", "text").toUpperCase(Locale.ROOT);
        if (!recfm.matches("TEXT|FB?A?|VB?A?")) {
            throw new IllegalArgumentException("Invalid recfm: " + recfm);
        }
        int lrecl = recfm.startsWith("F") ? positive(options, "lrecl", 0) : 0;
        if (recfm.startsWith("F") && lrecl == 0) {
            throw new IllegalArgumentException("recfm " + recfm + " needs lrecl");
        }
        String defaultCc = recfm.endsWith("A") ? "asa" : "none";
        CarriageControl carriageControl = switch (last(options, "cc", defaultCc).toLowerCase(Locale.ROOT)) {
            case "asa", "a" -> CarriageControl.ASA;
            case "none", "n" -> CarriageControl.NONE;
            default -> throw new IllegalArgumentException("Invalid cc: " + last(options, "cc", ""));
        };
        PrintFormat format = format(options);
        String formName = last(options, "form", "greenbar");
        Form form = switch (formName.toLowerCase(Locale.ROOT)) {
            case "greenbar" -> Form.greenBar(format);
            case "plain" -> Form.plain();
            default -> Form.thinreports(directory.resolve(formName), Map.of());
        };
        List<Path> fonts = new ArrayList<>();
        for (String font : options.getOrDefault("font", List.of())) {
            fonts.add(directory.resolve(font));
        }
        Charset encoding;
        try {
            encoding = Charset.forName(last(options, "encoding", "UTF-8"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid encoding: " + last(options, "encoding", ""), e);
        }
        return new PrintOptions(format, form, carriageControl, fonts, encoding, positive(options, "copies", 1),
                recfm, lrecl);
    }

    /**
     * A printer with these options.
     *
     * @param out where the PDF document is written
     * @return the printer
     * @throws IOException when a font or the form cannot be loaded
     */
    public LinePrinter printer(OutputStream out) throws IOException {
        LinePrinter.Builder builder = LinePrinter.builder().format(format).form(form).carriageControl(carriageControl);
        fonts.forEach(builder::font);
        return builder.build(out);
    }

    /**
     * Prints the input once per copy, each copy on new pages.
     *
     * @param printer the printer
     * @param input opens the input for each copy
     * @throws IOException when the input cannot be read or the pages cannot be written
     */
    public void printCopies(LinePrinter printer, InputSource input) throws IOException {
        for (int count = 0; count < copies; count++) {
            printer.eject();
            try (InputStream in = input.open()) {
                Records.print(printer, in, recordFormat, recordLength, encoding);
            }
        }
    }

    /** Opens the input, once per copy. */
    @FunctionalInterface
    public interface InputSource {
        /**
         * Opens the input.
         *
         * @return the input
         * @throws IOException when it cannot be opened
         */
        InputStream open() throws IOException;
    }

    private static PrintFormat format(Map<String, List<String>> options) {
        float[] paper = PrintFormat.paperSize(last(options, "paper", "15x11in"));
        int columns = positive(options, "columns", 132);
        int lines = positive(options, "lines", 66);
        float columnPitch = pitch(options, "cpi", columns, paper[0]);
        float linePitch = pitch(options, "lpi", lines, paper[1]);
        PrintFormat format = PrintFormat.of(paper[0], paper[1], columns, lines, columnPitch, linePitch);
        String channels = last(options, "channels", null);
        if (channels != null) {
            Map<Integer, Integer> map = new TreeMap<>();
            for (String channel : channels.strip().split("[,;/ ]+")) {
                String[] parts = channel.split(":");
                if (parts.length != 2) {
                    throw new IllegalArgumentException("Invalid channels: " + channels);
                }
                try {
                    map.put(Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid channels: " + channels, e);
                }
            }
            format = format.withChannels(map);
        }
        return format;
    }

    /**
     * The pitch of an explicit {@code cpi} or {@code lpi}, else the standard 10 cpi or 6 lpi when
     * it fits on the paper, else the pitch that fills the paper inside a quarter-inch margin.
     */
    private static float pitch(Map<String, List<String>> options, String name, int count, float paper) {
        String value = last(options, name, null);
        if (value != null) {
            float perInch;
            try {
                perInch = Float.parseFloat(value.strip());
            } catch (NumberFormatException e) {
                perInch = 0;
            }
            if (perInch <= 0) {
                throw new IllegalArgumentException("Invalid " + name + ": " + value);
            }
            return PrintFormat.INCH / perInch;
        }
        float standard = PrintFormat.INCH / (name.equals("cpi") ? 10 : 6);
        return count * standard <= paper ? standard : (paper - 2 * STANDARD_MARGIN) / count;
    }

    private static int positive(Map<String, List<String>> options, String name, int defaultValue) {
        String value = last(options, name, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            int number = Integer.parseInt(value.strip());
            if (number > 0) {
                return number;
            }
        } catch (NumberFormatException e) {
            // Reported below.
        }
        throw new IllegalArgumentException("Invalid " + name + ": " + value);
    }

    private static String last(Map<String, List<String>> options, String name, String defaultValue) {
        List<String> values = options.get(name);
        return values == null || values.isEmpty() ? defaultValue : values.get(values.size() - 1);
    }
}
