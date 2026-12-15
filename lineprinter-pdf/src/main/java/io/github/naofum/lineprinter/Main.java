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

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The {@code lp2pdf} command: prints a text file as a line printer listing in PDF.
 *
 * <pre>
 * lp2pdf [options] [INPUT [OUTPUT]]
 * </pre>
 *
 * <p>Options are {@code --name value}, {@code --name=value}, or, as in an MVS {@code PARM}, one
 * argument {@code NAME=value,NAME=value}. Without INPUT the command reads the file of the
 * environment variable {@code DD_SYSUT1}, else standard input; without OUTPUT it writes the file
 * of {@code DD_SYSUT2}, else standard output. Run {@code lp2pdf --help} for the options.
 */
public final class Main {

    /** Return code for invalid options. */
    static final int RC_USAGE = 12;
    /** Return code for input or output errors. */
    static final int RC_IO = 16;

    private static final Set<String> OPTIONS = Set.of("cc", "paper", "columns", "lines", "cpi", "lpi",
            "channels", "form", "font", "encoding", "copies", "recfm", "lrecl");
    private static final float STANDARD_MARGIN = 0.25f * PrintFormat.INCH;

    private static final String HELP = """
            Usage: lp2pdf [options] [INPUT [OUTPUT]]
            Prints a text file as a line printer listing in PDF.

            INPUT defaults to $DD_SYSUT1, else standard input; OUTPUT to $DD_SYSUT2, else
            standard output. Options can also be given as one argument NAME=value,NAME=value.

              --cc asa|none        Carriage control in column 1 (default: none)
              --paper SIZE         15x11in (default), A4L, A4, B4L, B4, A3L, LETTERL,
                                   or WIDTHxHEIGHT with in, mm (default), or pt
              --columns N          Print positions per line (default: 132)
              --lines N            Lines per page (default: 66)
              --cpi N              Characters per inch (default: 10, smaller if it does not fit)
              --lpi N              Lines per inch (default: 6, smaller if it does not fit)
              --channels LIST      Carriage control channels, CH:LINE,... (default: 1:1,12:LINES-6)
              --form NAME          greenbar (default), plain, or a Thinreports layout file (.tlf)
              --font FILE          TrueType/OpenType font for characters not in Courier, such as
                                   Japanese; can be repeated
              --encoding NAME      Encoding of the input (default: UTF-8)
              --recfm FORMAT       Input records: text lines (default); F, FB: fixed-length
                                   records of --lrecl bytes without separators; V, VB: records
                                   with a 2-byte big-endian length prefix (JCOBOL). A suffix A,
                                   as in FBA, means --cc asa unless --cc is given
              --lrecl N            Record length for --recfm F
              --copies N           Number of copies (default: 1)
              --help               Shows this help
            """;

    private Main() {
    }

    /**
     * Runs the command and exits with its return code.
     *
     * @param args the arguments
     */
    public static void main(String[] args) {
        System.exit(run(args, System.in, System.out, System.err, System.getenv()));
    }

    /**
     * Runs the command.
     *
     * @param args the arguments
     * @param stdin standard input
     * @param stdout standard output
     * @param stderr standard error, for messages
     * @param env environment variables
     * @return 0 when the listing was written, {@value #RC_USAGE} for invalid options, or
     *     {@value #RC_IO} for input or output errors
     */
    static int run(String[] args, InputStream stdin, OutputStream stdout, PrintStream stderr,
            Map<String, String> env) {
        Map<String, List<String>> options = new LinkedHashMap<>();
        List<String> files = new ArrayList<>();
        PrintFormat format;
        CarriageControl carriageControl;
        Form form;
        Charset encoding;
        int copies;
        String recfm;
        int lrecl;
        try {
            for (int index = 0; index < args.length; index++) {
                String arg = args[index];
                if (arg.equals("--help") || arg.equals("-h")) {
                    stderr.print(HELP);
                    return 0;
                }
                if (arg.startsWith("--")) {
                    int equals = arg.indexOf('=');
                    String name = (equals < 0 ? arg.substring(2) : arg.substring(2, equals)).toLowerCase(Locale.ROOT);
                    if (!OPTIONS.contains(name)) {
                        throw new IllegalArgumentException("Unknown option " + arg);
                    }
                    String value;
                    if (equals >= 0) {
                        value = arg.substring(equals + 1);
                    } else if (index + 1 < args.length) {
                        value = args[++index];
                    } else {
                        throw new IllegalArgumentException("Missing value of " + arg);
                    }
                    options.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
                } else if (isParm(arg)) {
                    parseParm(arg, options);
                } else {
                    files.add(arg);
                }
            }
            if (files.size() > 2) {
                throw new IllegalArgumentException("Too many files: " + files);
            }
            format = format(options);
            recfm = last(options, "recfm", "text").toUpperCase(Locale.ROOT);
            if (!recfm.matches("TEXT|FB?A?|VB?A?")) {
                throw new IllegalArgumentException("Invalid recfm: " + recfm);
            }
            lrecl = recfm.startsWith("F") ? positive(options, "lrecl", 0) : 0;
            if (recfm.startsWith("F") && lrecl == 0) {
                throw new IllegalArgumentException("--recfm " + recfm + " needs --lrecl");
            }
            String defaultCc = recfm.endsWith("A") ? "asa" : "none";
            carriageControl = switch (last(options, "cc", defaultCc).toLowerCase(Locale.ROOT)) {
                case "asa", "a" -> CarriageControl.ASA;
                case "none", "n" -> CarriageControl.NONE;
                default -> throw new IllegalArgumentException("Invalid cc: " + last(options, "cc", ""));
            };
            String formName = last(options, "form", "greenbar");
            form = switch (formName.toLowerCase(Locale.ROOT)) {
                case "greenbar" -> Form.greenBar(format);
                case "plain" -> Form.plain();
                default -> Form.thinreports(Path.of(formName), Map.of());
            };
            encoding = Charset.forName(last(options, "encoding", "UTF-8"));
            copies = positive(options, "copies", 1);
        } catch (IOException e) {
            stderr.println("LP2PDF: " + e);
            return RC_IO;
        } catch (IllegalArgumentException e) {
            stderr.println("LP2PDF: " + e.getMessage());
            stderr.println("LP2PDF: Run lp2pdf --help for the options");
            return RC_USAGE;
        }

        String input = files.size() > 0 ? files.get(0) : env.getOrDefault("DD_SYSUT1", "-");
        String output = files.size() > 1 ? files.get(1) : env.getOrDefault("DD_SYSUT2", "-");
        Path copy = null;
        try {
            Path source;
            if (input.equals("-")) {
                copy = Files.createTempFile("lp2pdf", ".txt");
                Files.copy(stdin, copy, StandardCopyOption.REPLACE_EXISTING);
                source = copy;
            } else {
                source = Path.of(input);
            }
            OutputStream out = output.equals("-") ? new NonClosing(stdout) : Files.newOutputStream(Path.of(output));
            LinePrinter.Builder builder = LinePrinter.builder().format(format).form(form)
                    .carriageControl(carriageControl);
            for (String font : options.getOrDefault("font", List.of())) {
                builder.font(Path.of(font));
            }
            try (LinePrinter printer = builder.build(out)) {
                for (int count = 0; count < copies; count++) {
                    printer.eject();
                    try (InputStream in = new BufferedInputStream(Files.newInputStream(source))) {
                        printRecords(printer, in, recfm, lrecl, encoding);
                    }
                }
            }
            return 0;
        } catch (IOException | RuntimeException e) {
            stderr.println("LP2PDF: " + e);
            return RC_IO;
        } finally {
            if (copy != null) {
                try {
                    Files.deleteIfExists(copy);
                } catch (IOException e) {
                    stderr.println("LP2PDF: " + e);
                }
            }
        }
    }

    private static void printRecords(LinePrinter printer, InputStream in, String recfm, int lrecl, Charset encoding)
            throws IOException {
        if (recfm.equals("TEXT")) {
            printer.printAll(new BufferedReader(new InputStreamReader(in, encoding)));
            return;
        }
        while (true) {
            int length = lrecl;
            if (recfm.startsWith("V")) {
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
            if (record.length == 0 && length > 0) {
                return;
            }
            if (record.length < length) {
                throw new IOException("Truncated record: " + record.length + " of " + length + " bytes");
            }
            printer.print(new String(record, encoding));
        }
    }

    /** Whether an argument is a PARM such as {@code CC=ASA,FORM=PLAIN}. */
    private static boolean isParm(String arg) {
        int equals = arg.indexOf('=');
        return equals > 0 && OPTIONS.contains(arg.substring(0, equals).toLowerCase(Locale.ROOT));
    }

    /** Parses a PARM. A part without {@code =} continues the previous value, as in {@code CHANNELS=1:1,12:60}. */
    private static void parseParm(String parm, Map<String, List<String>> options) {
        String name = null;
        for (String part : parm.split(",", -1)) {
            int equals = part.indexOf('=');
            String key = equals > 0 ? part.substring(0, equals).toLowerCase(Locale.ROOT) : null;
            if (key != null && OPTIONS.contains(key)) {
                name = key;
                options.computeIfAbsent(name, k -> new ArrayList<>()).add(part.substring(equals + 1));
            } else if (name != null) {
                List<String> values = options.get(name);
                values.set(values.size() - 1, values.get(values.size() - 1) + "," + part);
            } else {
                throw new IllegalArgumentException("Invalid PARM: " + parm);
            }
        }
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
            for (String channel : channels.split("[,;/ ]+")) {
                String[] parts = channel.split(":");
                if (parts.length != 2) {
                    throw new IllegalArgumentException("Invalid channels: " + channels);
                }
                map.put(Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()));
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
            float perInch = Float.parseFloat(value);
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
        return values == null ? defaultValue : values.get(values.size() - 1);
    }

    /** Standard output, which closing the printer must not close. */
    private static final class NonClosing extends FilterOutputStream {
        NonClosing(OutputStream out) {
            super(out);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            out.write(bytes, offset, length);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }
}
