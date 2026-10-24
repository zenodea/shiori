# Shiori

Shiori is a Kotlin + Compose Desktop app for browsing manga sources, selecting chapters, and exporting Kindle-ready files.

## Run

Install JDK 21, then run the desktop app with:

```sh
./gradlew :app:run
```

Build and test the project with `./gradlew build`.

## Kindle USB troubleshooting

If a USB transfer reports that the Kindle is busy, Shiori identifies the process macOS reports as owning the Kindle's USB interface when available. It does not kill system or user processes. See [Kindle USB / MTP troubleshooting](docs/kindle-mtp-troubleshooting.md) for safe recovery steps.
