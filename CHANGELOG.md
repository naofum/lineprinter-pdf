# Changelog

All notable changes to this project are documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/).

## [0.2.0] - 2026-12-22

### Security

- Updated thinreports-java to 2.1.1 to fix known vulnerabilities.

## [0.1.0] - 2026-12-16

### Added

- `LinePrinter`: prints text lines on a grid of print positions into PDF, with ASA carriage
  control or form feeds, East Asian wide characters in two positions, and fallback fonts.
- `PrintFormat`: paper size, columns, lines, pitches, and carriage control channels (FCB);
  the 15 x 11 inch continuous form by default.
- `Form`: green bar continuous form, plain paper, or a Thinreports layout as the background.
- The `lp2pdf` command, with options as arguments or an MVS-style PARM, `DD_SYSUT1` and
  `DD_SYSUT2` for use from JCL, and text, fixed-length, and JCOBOL variable-length records.
- `PrintOptions` and `Records`: the command options and record formats, for other tools.
- `PdfSysoutWriter`: the JCOBOL SYSOUT writer `pdf`, with `fcb.NAME` and `forms.NAME`
  settings for the `FCB` and `FORMS` of DD statements, and `COPIES`.

[0.2.0]: https://github.com/naofum/lineprinter-pdf/releases/tag/v0.2.0
[0.1.0]: https://github.com/naofum/lineprinter-pdf/releases/tag/v0.1.0
