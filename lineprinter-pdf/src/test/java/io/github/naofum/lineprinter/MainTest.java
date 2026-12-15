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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

class MainTest {

    @TempDir
    Path dir;

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    private int run(Map<String, String> env, String stdin, String... args) {
        return Main.run(args, new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)), stdout,
                new PrintStream(stderr, true, StandardCharsets.UTF_8), env);
    }

    @Test
    void readsAndWritesTheSysut1AndSysut2DdsWithAParm() throws IOException {
        Path in = dir.resolve("in.txt");
        Path out = dir.resolve("out.pdf");
        Files.writeString(in, "1PAGE ONE\n1PAGE TWO\n");

        int rc = run(Map.of("DD_SYSUT1", in.toString(), "DD_SYSUT2", out.toString()), "",
                "CC=ASA,PAPER=A4L,FORM=PLAIN,CHANNELS=1:2,12:40", "--copies=2");

        assertThat(rc).isZero();
        byte[] pdf = Files.readAllBytes(out);
        assertThat(LinePrinterTest.pages(pdf)).isEqualTo(4);
        assertThat(LinePrinterTest.text(pdf, 3).strip()).isEqualTo("PAGE ONE");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getPage(0).getMediaBox().getWidth()).isCloseTo(297 * PrintFormat.MM, within(0.1f));
            assertThat(document.getPage(0).getResources().getXObjectNames()).isEmpty();
        }
    }

    @Test
    void readsFixedAndVariableRecords() throws IOException {
        Path fixed = dir.resolve("fba");
        Files.writeString(fixed, String.format("%-10s%-10s%-10s", "1TITLE", " ONE", "1SECOND"));
        Path out = dir.resolve("fba.pdf");
        assertThat(run(Map.of(), "", "RECFM=FBA,LRECL=10", fixed.toString(), out.toString())).isZero();
        assertThat(LinePrinterTest.pages(Files.readAllBytes(out))).isEqualTo(2);
        assertThat(LinePrinterTest.text(Files.readAllBytes(out), 1).strip().split("\\R"))
                .containsExactly("TITLE", "ONE");

        Path variable = dir.resolve("vb");
        ByteArrayOutputStream records = new ByteArrayOutputStream();
        for (String record : new String[] {"FIRST", "", "\u5408\u8A08"}) {
            byte[] bytes = record.getBytes(StandardCharsets.UTF_8);
            records.write(bytes.length >> 8);
            records.write(bytes.length & 0xFF);
            records.write(bytes);
        }
        Files.write(variable, records.toByteArray());
        Path vbOut = dir.resolve("vb.pdf");
        assertThat(run(Map.of(), "", "--recfm", "vb", variable.toString(), vbOut.toString())).isZero();
        assertThat(LinePrinterTest.text(Files.readAllBytes(vbOut), 1)).contains("FIRST");

        Files.write(variable, new byte[] {0, 9, 'A'});
        assertThat(run(Map.of(), "", "--recfm", "v", variable.toString(), vbOut.toString())).isEqualTo(Main.RC_IO);
        assertThat(run(Map.of(), "", "--recfm", "f", variable.toString(), vbOut.toString())).isEqualTo(Main.RC_USAGE);
    }

    @Test
    void readsStandardInputAndWritesStandardOutput() throws IOException {
        int rc = run(Map.of(), "HELLO\nWORLD\n", "--form", "plain", "--lines", "60", "--paper", "8.5x11in");

        assertThat(rc).isZero();
        assertThat(LinePrinterTest.text(stdout.toByteArray(), 1)).contains("HELLO").contains("WORLD");
    }

    @Test
    void reportsInvalidOptions() {
        assertThat(run(Map.of(), "", "--nosuch", "x")).isEqualTo(Main.RC_USAGE);
        assertThat(run(Map.of(), "", "--cc", "x")).isEqualTo(Main.RC_USAGE);
        assertThat(run(Map.of(), "", "--paper", "A4", "--cpi", "10")).isEqualTo(Main.RC_USAGE);
        assertThat(stderr.toString(StandardCharsets.UTF_8)).contains("do not fit");
        assertThat(run(Map.of(), "", dir.resolve("missing.txt").toString(), dir.resolve("o.pdf").toString()))
                .isEqualTo(Main.RC_IO);
    }

    @Test
    void shrinksThePitchWhenTheStandardPitchDoesNotFit() throws IOException {
        Path out = dir.resolve("a4.pdf");
        int rc = run(Map.of(), "X\n", "--paper", "A4L", "-", out.toString());

        assertThat(rc).isZero();
        assertThat(LinePrinterTest.pages(Files.readAllBytes(out))).isEqualTo(1);
    }

    @Test
    void parsesPaperSizes() {
        assertThat(PrintFormat.paperSize("15x11in")).containsExactly(1080f, 792f);
        assertThat(PrintFormat.paperSize("100 x 50")[0]).isCloseTo(100 * PrintFormat.MM, within(0.01f));
        assertThat(PrintFormat.paperSize("612x792pt")).containsExactly(612f, 792f);
        assertThatThrownBy(() -> PrintFormat.paperSize("huge")).isInstanceOf(IllegalArgumentException.class);
    }
}
