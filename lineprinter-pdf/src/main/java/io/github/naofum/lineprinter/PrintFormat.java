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

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The geometry of a printed page: paper size, print grid, and carriage control channels (the
 * forms control buffer, FCB). Lengths are in points (1/72 inch).
 *
 * @param paperWidth width of the paper
 * @param paperHeight height of the paper
 * @param columns print positions per line
 * @param lines lines per page
 * @param columnPitch width of one print position
 * @param linePitch height of one line
 * @param left distance from the left edge of the paper to the first print position
 * @param top distance from the top edge of the paper to the first line
 * @param channels carriage control channels (1-12) and their lines (1-based)
 */
public record PrintFormat(
        float paperWidth,
        float paperHeight,
        int columns,
        int lines,
        float columnPitch,
        float linePitch,
        float left,
        float top,
        Map<Integer, Integer> channels) {

    /** Points per inch. */
    public static final float INCH = 72f;

    /** Points per millimetre. */
    public static final float MM = 72f / 25.4f;

    private static final Pattern SIZE = Pattern.compile(
            "([0-9]+(?:\\.[0-9]+)?)\\s*[xX*]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(in|mm|pt)?");

    /**
     * Validates the format and copies the channels.
     */
    public PrintFormat {
        if (paperWidth <= 0 || paperHeight <= 0 || columns < 1 || lines < 1 || columnPitch <= 0
                || linePitch <= 0) {
            throw new IllegalArgumentException("Invalid print format");
        }
        if (left + columns * columnPitch > paperWidth + 0.01f || top + lines * linePitch > paperHeight + 0.01f) {
            throw new IllegalArgumentException(String.format(Locale.ROOT,
                    "%d columns x %d lines do not fit on %.1f x %.1f pt paper",
                    columns, lines, paperWidth, paperHeight));
        }
        TreeMap<Integer, Integer> copy = new TreeMap<>(channels);
        copy.putIfAbsent(1, 1);
        for (Map.Entry<Integer, Integer> channel : copy.entrySet()) {
            if (channel.getKey() < 1 || channel.getKey() > 12 || channel.getValue() < 1
                    || channel.getValue() > lines) {
                throw new IllegalArgumentException("Invalid channel " + channel.getKey() + " at line "
                        + channel.getValue());
            }
        }
        channels = Collections.unmodifiableMap(copy);
    }

    /**
     * The standard US continuous form: 15 x 11 inches, 132 columns at 10 characters per inch,
     * 66 lines at 6 lines per inch, centred on the paper, with channel 1 at line 1 and channel
     * 12 at line 60.
     *
     * @return the format
     */
    public static PrintFormat continuousForm() {
        return of(15 * INCH, 11 * INCH, 132, 66, INCH / 10, INCH / 6);
    }

    /**
     * A grid centred on the paper.
     *
     * @param paperWidth width of the paper in points
     * @param paperHeight height of the paper in points
     * @param columns print positions per line
     * @param lines lines per page
     * @param columnPitch width of one print position in points
     * @param linePitch height of one line in points
     * @return the format, with channel 1 at line 1 and channel 12 at 6 lines before the end
     */
    public static PrintFormat of(float paperWidth, float paperHeight, int columns, int lines, float columnPitch,
            float linePitch) {
        float left = (paperWidth - columns * columnPitch) / 2;
        float top = (paperHeight - lines * linePitch) / 2;
        return new PrintFormat(paperWidth, paperHeight, columns, lines, columnPitch, linePitch,
                Math.max(0, left), Math.max(0, top), Map.of(1, 1, 12, Math.max(1, lines - 6)));
    }

    /**
     * A grid that fills the paper inside the given margins.
     *
     * @param paperWidth width of the paper in points
     * @param paperHeight height of the paper in points
     * @param columns print positions per line
     * @param lines lines per page
     * @param margin margin on every side in points
     * @return the format
     */
    public static PrintFormat fit(float paperWidth, float paperHeight, int columns, int lines, float margin) {
        return of(paperWidth, paperHeight, columns, lines, (paperWidth - 2 * margin) / columns,
                (paperHeight - 2 * margin) / lines);
    }

    /**
     * A copy with other carriage control channels.
     *
     * @param newChannels channels (1-12) and their lines (1-based); channel 1 defaults to line 1
     * @return the format
     */
    public PrintFormat withChannels(Map<Integer, Integer> newChannels) {
        return new PrintFormat(paperWidth, paperHeight, columns, lines, columnPitch, linePitch, left, top,
                newChannels);
    }

    /**
     * The line of a carriage control channel.
     *
     * @param channel the channel, 1-12
     * @return its line (1-based), or 0 when the channel is not defined
     */
    public int channelLine(int channel) {
        return channels.getOrDefault(channel, 0);
    }

    /**
     * Parses a paper size: a name ({@code 15x11in}, {@code A4L}, {@code A4}, {@code B4L},
     * {@code B4}, {@code A3L}, {@code LETTERL}) or {@code WIDTHxHEIGHT} with the unit {@code in},
     * {@code mm}, or {@code pt} (default {@code mm}). A trailing {@code L} means landscape.
     *
     * @param text the size
     * @return width and height in points
     */
    public static float[] paperSize(String text) {
        String name = text.strip().toUpperCase(Locale.ROOT);
        switch (name) {
            case "CONTINUOUS", "15X11", "15X11IN":
                return new float[] {15 * INCH, 11 * INCH};
            case "A4":
                return new float[] {210 * MM, 297 * MM};
            case "A4L":
                return new float[] {297 * MM, 210 * MM};
            case "A3":
                return new float[] {297 * MM, 420 * MM};
            case "A3L":
                return new float[] {420 * MM, 297 * MM};
            case "B4":
                return new float[] {257 * MM, 364 * MM};
            case "B4L":
                return new float[] {364 * MM, 257 * MM};
            case "LETTER":
                return new float[] {8.5f * INCH, 11 * INCH};
            case "LETTERL":
                return new float[] {11 * INCH, 8.5f * INCH};
            default:
                break;
        }
        Matcher matcher = SIZE.matcher(text.strip().toLowerCase(Locale.ROOT));
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Invalid paper size: " + text);
        }
        float unit = switch (matcher.group(3) == null ? "mm" : matcher.group(3)) {
            case "in" -> INCH;
            case "pt" -> 1f;
            default -> MM;
        };
        return new float[] {Float.parseFloat(matcher.group(1)) * unit, Float.parseFloat(matcher.group(2)) * unit};
    }
}
