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

import static org.assertj.core.api.Assertions.assertThat;

import io.github.naofum.jcobol.jcl.JclExpander;
import io.github.naofum.jcobol.jcl.ProcedureLibrary;
import io.github.naofum.jcobol.jcl.exec.AllocatedDd;
import io.github.naofum.jcobol.jcl.exec.JobResult;
import io.github.naofum.jcobol.jcl.exec.JobRunner;
import io.github.naofum.jcobol.jcl.exec.ProgramLauncher;
import io.github.naofum.jcobol.jcl.exec.StepProgram;
import io.github.naofum.jcobol.jcl.exec.SysoutOutput;
import io.github.naofum.jcobol.jcl.exec.SysoutWriter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.ServiceLoader;

class PdfSysoutWriterTest {

    @TempDir
    Path directory;

    private JobResult run(String routing, String... jcl) throws IOException {
        StepProgram program = context -> {
            AllocatedDd report = context.dd("REPORT").orElseThrow();
            if ("FBA".equals(report.recordFormat())) {
                String records = String.format("%-20s%-20s%-20s", "1TITLE", " DETAIL", "1PAGE TWO");
                Files.writeString(report.path(), records);
            } else {
                Files.writeString(report.path(), "TITLE\nDETAIL\n\f\nPAGE TWO\n");
            }
            return 0;
        };
        ProgramLauncher launcher = (name, libraries) -> Optional.of(program);
        Path file = directory.resolve("sysout.properties");
        Files.writeString(file, routing);
        JobRunner.Options options = new JobRunner.Options(directory.resolve("datasets"), directory.resolve("work"),
                List.of(), StandardCharsets.UTF_8, Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC));
        Properties properties = new Properties();
        properties.load(Files.newBufferedReader(file));
        SysoutOutput output = SysoutOutput.of(properties, directory, List.of(new PdfSysoutWriter()));
        return new JobRunner(options, List.of(launcher), output)
                .run(new JclExpander(ProcedureLibrary.none()).expand(String.join("\n", jcl) + "\n", "JOB"));
    }

    @Test
    void printsFixedAsaRecordsWithTheFcbAndCopiesOfTheDd() throws IOException {
        JobResult result = run("""
                A.writer = pdf
                A.form = plain
                A.fcb.STD2 = 1:3,12:60
                """,
                "//MYJOB JOB",
                "//S1 EXEC PGM=PRINT",
                "//REPORT DD SYSOUT=A,FCB=STD2,COPIES=2,DCB=(RECFM=FBA,LRECL=20)");

        Path pdf = result.directory().resolve("S1.REPORT.pdf");
        assertThat(log(result)).contains("JCB010I S1.REPORT CLASS A - WRITTEN BY PDF TO S1.REPORT.pdf");
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            assertThat(document.getNumberOfPages()).isEqualTo(4);
            assertThat(text(document, 1)).isEqualTo("TITLE\nDETAIL");
            assertThat(text(document, 4)).isEqualTo("PAGE TWO");
            assertThat(document.getPage(0).getResources().getXObjectNames()).isEmpty();
        }
    }

    @Test
    void printsTextLinesWithFormFeedsOnTheFormOfTheDdInAnOutputDirectory() throws IOException {
        JobResult result = run("""
                *.writer = ignored
                B.writer = pdf
                B.paper = A4L
                B.forms.INV1 = greenbar
                B.output = pdf
                """,
                "//MYJOB JOB",
                "//S1 EXEC PGM=PRINT",
                "//REPORT DD SYSOUT=(B,,INV1)");

        Path pdf = directory.resolve("pdf").resolve("MYJOB." + result.jobId() + ".S1.REPORT.pdf");
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            assertThat(document.getNumberOfPages()).isEqualTo(2);
            assertThat(document.getPage(0).getMediaBox().getWidth()).isGreaterThan(800);
            assertThat(document.getPage(0).getResources().getXObjectNames()).hasSize(1);
            assertThat(text(document, 2)).isEqualTo("PAGE TWO");
        }
    }

    @Test
    void reportsAnFcbWithoutASetting() throws IOException {
        JobResult result = run("A.writer = pdf\n",
                "//MYJOB JOB",
                "//S1 EXEC PGM=PRINT",
                "//REPORT DD SYSOUT=A,FCB=STD9");

        assertThat(result.exitCode()).isZero();
        assertThat(log(result))
                .contains("JCB011E S1.REPORT CLASS A - NOT WRITTEN BY PDF: FCB=STD9 has no fcb.STD9 setting");
        assertThat(result.directory().resolve("S1.REPORT.pdf")).doesNotExist();
    }

    @Test
    void isFoundByTheServiceLoader() {
        assertThat(ServiceLoader.load(SysoutWriter.class).stream().map(ServiceLoader.Provider::get)
                .map(SysoutWriter::name)).contains("pdf");
    }

    private static List<String> log(JobResult result) throws IOException {
        return Files.readAllLines(result.directory().resolve("JESYSMSG"), StandardCharsets.UTF_8);
    }

    private static String text(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document).strip().replace(System.lineSeparator(), "\n");
    }
}
