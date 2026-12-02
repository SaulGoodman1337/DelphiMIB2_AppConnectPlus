# releases/

Jeder Unterordner wird beim Push auf `main` vom Workflow `.github/workflows/publish-release.yml` zu einem
GitHub-Release mit dem Ordnernamen als Tag. Aufbau und Tag-Präfixe stehen im Kopf des Workflows.
SD-Pakete: `sd-<name>-<datum>`, Text mit `Kanal: stabil` oder `Kanal: test`, ZIP im Kartenformat.
