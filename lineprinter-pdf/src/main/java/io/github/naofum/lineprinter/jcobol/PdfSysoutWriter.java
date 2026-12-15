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
package io.github.naofum.lineprinter.jcobol;

import io.github.naofum.jcobol.jcl.exec.SysoutDataset;
import io.github.naofum.jcobol.jcl.exec.SysoutSettings;
import io.github.naofum.jcobol.jcl.exec.SysoutWriter;
import io.github.naofum.lineprinter.LinePrinter;
import io.github.naofum.lineprinter.PrintOptions;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The JCOBOL SYSOUT writer {@code pdf}: prints SYSOUT datasets of an output class as line
 * printer PDF after the job, next to the spool file ({@code <step>.<dd>.pdf}).
 *
 * <p>Settings of the class in the JCOBOL SYSOUT routing file:
 *
 * <ul>
 * <li>The {@link PrintOptions} names, such as {@code paper}, {@code form}, {@code font}
 *     (several fonts separated by commas), or {@code cc}.</li>
 * <li>{@code fcb.NAME}: the carriage control channels for {@code FCB=NAME} on the DD statement,
 *     as {@code CH:LINE,...}.</li>
 * <li>{@code forms.NAME}: the form for {@code FORMS=NAME} or {@code SYSOUT=(class,,NAME)}:
 *     {@code greenbar}, {@code plain}, or a Thinreports layout file.</li>
 * <li>{@code output}: a directory for the PDF files instead of the job directory; they are then
 *     named {@code <job>.<jobid>.<step>.<dd>.pdf}.</li>
 * </ul>
 *
 * <p>{@code COPIES=} on the DD statement prints that many copies. Without {@code recfm}, the
 * record format comes from the dataset: fixed-length records when it is {@code F...} with a
 * record length, its size is a multiple of it, and it has no line feeds; JCOBOL variable records
 * for {@code V...}; text lines otherwise, as programs write them with {@code ADVANCING} and
 * utilities write messages. A format ending in {@code A} means ASA carriage control.
 */
public final class PdfSysoutWriter implements SysoutWriter {

    /** Creates the writer; JCOBOL creates it with {@link java.util.ServiceLoader}. */
    public PdfSysoutWriter() {
    }

    @Override
    public String name() {
        return "pdf";
    }

    @Override
    public Path write(SysoutDataset sysout, SysoutSettings settings) throws IOException {
        Map<String, List<String>> options = new HashMap<>();
        for (Map.Entry<String, String> entry : settings.values().entrySet()) {
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            if (PrintOptions.NAMES.contains(key)) {
                List<String> values = new ArrayList<>();
                if (key.equals("font")) {
                    for (String font : entry.getValue().split(",")) {
                        if (!font.isBlank()) {
                            values.add(font.strip());
                        }
                    }
                } else {
                    values.add(entry.getValue().strip());
                }
                options.put(key, values);
            }
        }
        if (!options.containsKey("recfm")) {
            recordFormat(sysout, options);
        }
        if (!options.containsKey("encoding")) {
            options.put("encoding", List.of(sysout.charset().name()));
        }
        sysout.parameter("FCB").ifPresent(fcb -> options.put("channels",
                List.of(required(settings, "fcb." + fcb, "FCB=" + fcb))));
        sysout.forms().ifPresent(forms -> options.put("form",
                List.of(required(settings, "forms." + forms, "FORMS=" + forms))));
        if (sysout.parameter("COPIES").isPresent()) {
            options.put("copies", List.of(Integer.toString(sysout.copies())));
        }

        PrintOptions print = PrintOptions.parse(options, settings.directory());
        Path output = settings.path("output")
                .map(directory -> directory.resolve(sysout.jobName() + "." + sysout.jobId() + "."
                        + sysout.path().getFileName() + ".pdf"))
                .orElse(sysout.outputPath("pdf"));
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (LinePrinter printer = print.printer(Files.newOutputStream(output))) {
            print.printCopies(printer, () -> new BufferedInputStream(Files.newInputStream(sysout.path())));
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(output);
            throw e;
        }
        return output;
    }

    /** A setting that a DD parameter needs. */
    private static String required(SysoutSettings settings, String key, String parameter) {
        return settings.value(key).orElseThrow(() -> new IllegalArgumentException(
                parameter + " has no " + key + " setting"));
    }

    /** The record format of the dataset, as it was written. */
    private static void recordFormat(SysoutDataset sysout, Map<String, List<String>> options) throws IOException {
        String format = sysout.recordFormat() == null ? "" : sysout.recordFormat().toUpperCase(Locale.ROOT);
        boolean asa = format.endsWith("A");
        String recfm = "TEXT";
        if (format.startsWith("V")) {
            recfm = format;
        } else if (format.startsWith("F") && sysout.recordLength() > 0
                && Files.size(sysout.path()) % sysout.recordLength() == 0 && !hasLineFeed(sysout.path())) {
            recfm = format;
            options.put("lrecl", List.of(Integer.toString(sysout.recordLength())));
        }
        options.put("recfm", List.of(recfm));
        if (asa && !options.containsKey("cc")) {
            options.put("cc", List.of("asa"));
        }
    }

    private static boolean hasLineFeed(Path path) throws IOException {
        byte[] buffer = new byte[8192];
        try (InputStream in = Files.newInputStream(path)) {
            for (int count = in.read(buffer); count > 0; count = in.read(buffer)) {
                for (int index = 0; index < count; index++) {
                    if (buffer[index] == '\n') {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
