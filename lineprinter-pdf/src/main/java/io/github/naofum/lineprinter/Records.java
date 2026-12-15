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
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Locale;

/**
 * Reads the records of a listing and prints them.
 *
 * <ul>
 * <li>{@code TEXT}: text lines.</li>
 * <li>{@code F}, {@code FB}: fixed-length records without separators.</li>
 * <li>{@code V}, {@code VB}: records with a 2-byte big-endian length prefix, as JCOBOL writes
 *     variable-length records (not the 4-byte MVS record descriptor word).</li>
 * </ul>
 *
 * <p>A trailing {@code A}, as in {@code FBA}, only marks ASA carriage control and does not
 * change how records are read.
 */
public final class Records {

    private Records() {
    }

    /**
     * Prints every record of an input.
     *
     * @param printer the printer
     * @param in the input
     * @param recordFormat {@code TEXT}, {@code F}, {@code FB}, {@code V}, or {@code VB}, with an
     *     optional {@code A}
     * @param recordLength the length of fixed-length records
     * @param encoding the charset of the records
     * @throws IOException when the input cannot be read, ends inside a record, or the pages
     *     cannot be written
     */
    public static void print(LinePrinter printer, InputStream in, String recordFormat, int recordLength,
            Charset encoding) throws IOException {
        String format = recordFormat.toUpperCase(Locale.ROOT);
        if (format.equals("TEXT")) {
            printer.printAll(new BufferedReader(new InputStreamReader(in, encoding)));
            return;
        }
        boolean variable = format.startsWith("V");
        if (!variable && recordLength < 1) {
            throw new IllegalArgumentException("Fixed-length records need a record length");
        }
        while (true) {
            int length = recordLength;
            if (variable) {
                int high = in.read();
                if (high < 0) {
                    return;
                }
                int low = in.read();
                if (low < 0) {
                    throw new IOException("Truncated record length");
                }
                length = high << 8 | low;
            }
            byte[] record = in.readNBytes(length);
            if (!variable && record.length == 0) {
                return;
            }
            if (record.length < length) {
                throw new IOException("Truncated record: " + record.length + " of " + length + " bytes");
            }
            printer.print(new String(record, encoding));
        }
    }
}
