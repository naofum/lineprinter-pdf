# Line Printer PDF

Prints text files and mainframe SYSOUT listings as PDF that looks like line printer output: a
fixed grid of print positions, ASA carriage control, and a preprinted background such as green
bar continuous form or a form designed in the
[Thinreports Editor](https://github.com/thinreports/thinreports-editor).

- 15 x 11 inch continuous form, 132 columns at 10 characters per inch and 66 lines at 6 lines per
  inch, by default; other papers (A4, B4, A3, Letter, or any size) and pitches.
- ASA carriage control (`RECFM=FBA`): blank, `0`, `-`, `+` (overprint), `1`, and channel skips
  `2`-`9`, `A`-`C` with a configurable forms control buffer (FCB).
- Without carriage control, form feeds start pages and full pages continue on the next one.
- Japanese and other East Asian wide characters occupy two print positions, with a font of your
  choice (for example IPA Gothic); Latin text uses Courier.
- Pages are cached in a temporary file as they are printed, so large listings need little memory.

The library uses [Apache PDFBox](https://pdfbox.apache.org/) and
[thinreports-java](https://github.com/naofum/thinreports-java), and needs Java 21.

## Command line

The release has `lp2pdf-<version>.zip` (unzip it and run `bin/lp2pdf`) and a runnable
`lineprinter-pdf-<version>-all.jar`.

```text
lp2pdf [options] [INPUT [OUTPUT]]

  --cc asa|none        Carriage control in column 1 (default: none)
  --paper SIZE         15x11in (default), A4L, A4, B4L, B4, A3L, LETTERL,
                       or WIDTHxHEIGHT with in, mm (default), or pt
  --columns N          Print positions per line (default: 132)
  --lines N            Lines per page (default: 66)
  --cpi N              Characters per inch (default: 10, smaller if it does not fit)
  --lpi N              Lines per inch (default: 6, smaller if it does not fit)
  --channels LIST      Carriage control channels, CH:LINE,... (default: 1:1,12:LINES-6)
  --form NAME          greenbar (default), plain, or a Thinreports layout file (.tlf)
  --font FILE          TrueType/OpenType font for characters not in Courier; can be repeated
  --encoding NAME      Encoding of the input (default: UTF-8)
  --recfm FORMAT       Input records: text lines (default); F, FB: fixed-length
                       records of --lrecl bytes without separators; V, VB: records
                       with a 2-byte big-endian length prefix (JCOBOL). A suffix A,
                       as in FBA, means --cc asa unless --cc is given
  --lrecl N            Record length for --recfm F
  --copies N           Number of copies (default: 1)
```

```bash
java -jar lineprinter-pdf-0.2.0-all.jar --cc asa --font ipag.ttf listing.txt listing.pdf
```

Without INPUT, the command reads the file named by the environment variable `DD_SYSUT1`, else
standard input; without OUTPUT, it writes the file of `DD_SYSUT2`, else standard output. Options
can also be one argument `NAME=value,NAME=value`, like an MVS `PARM`; a part without `=`
continues the previous value, as in `CHANNELS=1:1,12:60`.

| Return code | Meaning |
|---|---|
| 0 | The PDF was written |
| 12 | Invalid options |
| 16 | The input, a font, the form, or the output could not be read or written |

### From JCL with JCOBOL

With the [JCOBOL](https://github.com/naofum/jcobol) JCL runner, register the command in the
`--commands` file:

```properties
LP2PDF.command = java
LP2PDF.args    = -jar tools/lineprinter-pdf-0.2.0-all.jar ${PARM}
LP2PDF.log     = command
```

```jcl
//PRINT    EXEC PGM=LP2PDF,PARM='RECFM=FBA,LRECL=133,FONT=ipag.ttf'
//SYSUT1   DD DSN=MY.REPORT.LISTING,DISP=SHR
//SYSUT2   DD DSN=MY.REPORT.PDF,DISP=(NEW,CATLG)
```

JCOBOL keeps `RECFM=FBA` datasets as fixed-length records without line separators, so the PARM
gives the record format and length. SYSOUT spool files are text lines (the default).

### As a JCOBOL SYSOUT writer

The jar is also the `pdf` SYSOUT writer of JCOBOL 0.2.0 and later: after a job, it prints the
SYSOUT datasets of the output classes you route to it, with the `FCB`, `FORMS`, and
`COPIES` of their DD statements. Give a routing file with `jcobol job run --sysout FILE`:

```properties
classpath    = tools/lineprinter-pdf-0.2.0-all.jar
A.writer     = pdf
A.font       = fonts/ipag.ttf
A.fcb.STD1   = 1:1,12:60
A.forms.INV1 = forms/invoice.tlf
```

```jcl
//REPORT   DD SYSOUT=A,FCB=STD1,FORMS=INV1,COPIES=2
```

The PDF is written next to the spool file in the job directory, as `<step>.<dd>.pdf`, and the
job log shows `JCB010I S1.REPORT CLASS A - WRITTEN BY PDF TO S1.REPORT.pdf`.

| Setting | Meaning |
|---|---|
| `paper`, `columns`, `lines`, `cpi`, `lpi`, `channels`, `form`, `cc`, `encoding`, `recfm`, `lrecl`, `copies` | As the command options; `copies` applies when the DD has no `COPIES` |
| `font` | Font files, separated by commas |
| `fcb.NAME` | Channels for `FCB=NAME`, as `CH:LINE,...`; an `FCB` without a setting is an error (`JCB011E`) |
| `forms.NAME` | Form for `FORMS=NAME` or `SYSOUT=(class,,NAME)`: `greenbar`, `plain`, or a `.tlf` file |
| `output` | A directory for the PDF files, named `<job>.<jobid>.<step>.<dd>.pdf` |

Without `recfm`, the record format comes from the dataset: fixed-length records for `F...`
with a record length when the file has no line feeds, JCOBOL variable records for `V...`, and
text lines otherwise (reports written with `WRITE ... ADVANCING`, utility messages). A format
ending in `A` turns on ASA carriage control.

## Library

```kotlin
dependencies {
    implementation("io.github.naofum:lineprinter-pdf:0.2.0")
}
```

```java
try (LinePrinter printer = LinePrinter.builder()
        .format(PrintFormat.continuousForm())
        .carriageControl(CarriageControl.ASA)
        .font(Path.of("ipag.ttf"))
        .build(Files.newOutputStream(Path.of("listing.pdf")))) {
    printer.print("1PAGE TITLE");
    printer.print(" DETAIL LINE");
}
```

- `PrintFormat` is the page geometry: paper size, columns, lines, pitches, and the FCB channels
  (`withChannels`). `PrintFormat.of` centres the grid on the paper; `PrintFormat.fit` fills the
  paper inside a margin.
- `Form` is the background: `Form.greenBar(format)`, `Form.plain()`, or
  `Form.thinreports(tlf, values)` for a Thinreports layout. A layout should have the paper size
  of the format; for a custom size, use `"paper-type": "user"` with `"width"` and `"height"` in
  points (thinreports-java 2.1.0 or later). The form is rendered once and placed on every page.
- `LinePrinter.print` prints one line; `printAll` prints a reader; `eject` ends the page.

## Building

```bash
./gradlew build
```

While `jcobolVersion` in `gradle.properties` is a `-SNAPSHOT`, the build needs JCOBOL in the
local Maven repository: run `gradlew publishToMavenLocal` in the jcobol project first. The
tests that print Japanese use IPA Gothic from a
[thinreports-java](https://github.com/naofum/thinreports-java) checkout next to this project and
are skipped without it.

## License

[Apache License 2.0](LICENSE)
