# Bärenhöhle (HomeHub)

Native Android-App für private Hausautomation, zunächst Tapo L530 (HW 1.0, FW 1.3.1). Kein Server erforderlich. Drittanbieter-Kompatibilität in Tapo aktivieren.

## 0.3.2 – Individueller Aktivierungston
- Eigene PCM-WAV-Datei über „Aktivierungston auswählen“ importieren (8 oder 16 Bit, Mono/Stereo, 8–48 kHz, max. 3 Sekunden / 1 MiB). Originaldatei bleibt unverändert; lokaler App-Speicher, keine Übertragung ins öffentliche Repository.
- Datei wird als PCM dekodiert und im Speicher gehalten. Beim Hotword wird die Wiedergabe abgewartet, danach beginnt die Befehlsaufnahme. Standardton bleibt als Fallback verfügbar. Erfolgston und drei Fehlertöne unverändert.
- Importierte Datei bleibt bei signierten Updates erhalten. Auswahl funktioniert auch bei bereits aktivem Sprachassistenten.
- Nutzerdatei 201.wav (22.050 Hz, Mono, PCM 8 Bit, ca. 0,39 Sekunden) entspricht den Importbedingungen.

## 0.3.1 – Schnellere Sprachsteuerung
- Hotword auch bei mindestens 200 ms stabiler exakter Teilhypothese akzeptieren, ohne das reguläre Satzende abzuwarten. Audioblöcke auf 50 ms verkürzt. Sprachbefehle selbst erst nach finaler Erkennung ausführen.
- Direktsteuerung bekannter IP-Adressen parallel; WLAN-Suche nur bei Fehlern vor Schreibversuch. Identitätsprüfung und Bestätigung bleiben erhalten. Keine automatische Wiederholung nach unklarem Schreibresultat (verhindert doppelte relative Änderungen).
- Anzeige der Dauer der eigentlichen Netzwerksteuerung nach erfolgreichem Sprachbefehl. Reale Latenz und Fehlaktivierungen müssen am Smartphone getestet werden.

## 0.3.0 – experimentelle Offline-Sprachsteuerung
- Sprachassistent in der sichtbaren App aktivieren und Mikrofonberechtigung erteilen. Dauerhafter, abschaltbarer Vordergrunddienst mit Benachrichtigung; kein automatischer Neustart nach Gerätestart oder Zwangsstopp.
- Deutsches Vosk-Modell vosk-model-small-de-0.15 (Apache 2.0, https://alphacephei.com/vosk/models), Vosk Android und JNA. Modell wird beim Build von der festgelegten HTTPS-Quelle eingebunden und beim ersten Start lokal entpackt. APK wird deutlich größer.
- Hotword wird aus lokaler allgemeiner Spracherkennung erkannt (exakt „Bärenhöhle“ bzw. „Bären Höhle“). Noch kein speziell trainierter Wake-Word-Detektor; Erkennung, Akkuverbrauch und parallele Nutzung mit Google Assistant müssen praktisch getestet werden.
- Eigenständige synthetische Aktivierungstöne, kurzer Erfolgston und drei kurze Fehlertöne. Nach Aktivierungston bis zu neun Sekunden für den Befehl; während Signaltönen und Gerätesteuerung keine Audioaufnahme. Audio und erkannte Texte werden weder dauerhaft gespeichert noch übertragen.
- „Mach das Licht aus“ / „Licht aus“ schaltet alle verwalteten Lampen aus; benannte Lampen, Rufnamen, Räume, Gruppen und relative Helligkeit/Farbtemperatur. Unbekannte oder mehrdeutige Ziele und nicht unterstützte Befehle werden abgelehnt. Keine freie KI-Interpretation.
- Geräteidentität wird vor jedem Schreibbefehl geprüft; Fehlersignal bei Teilfehler. Keine Tapo-Zugangsdaten an Spracherkennungsdienste.
- Geräteverwaltung und Update-Prüfung bleiben unverändert. Praxistest steht aus.

## 0.2.1 – Update-Prüfung
- Am oberen Rand nach unten ziehen (Pull to refresh): Lampenstatus aktualisieren und parallel die neueste stabile GitHub-Veröffentlichung prüfen. Auch ohne Tapo-Anmeldung nutzbar.
- Alternativ Schaltfläche „Nach App-Updates suchen“. Keine neuere Version oder Netzwerkfehler werden separat angezeigt.
- Bei neuer Version Download-Dialog mit direktem APK-Link aus dem festgelegten Repository. Download im Browser, Installation nach Android-Bestätigung; keine stille Installation.
- Nur HTTPS-GitHub-Abfrage, keine Tapo-Zugangsdaten oder Gerätedaten werden übertragen. Versionsvergleich numerisch; APK-Signatur wird von Android beim Update geprüft.

## 0.2.0 – Geräteverwaltung
- Tapo-Anmeldung einmalig speichern (Android Keystore, AES-256-GCM); jederzeit ändern oder löschen. Keine Zugangsdaten im Repository, in der Cloud oder im Diagnoseprotokoll.
- Automatische Suche beim Start nach gespeicherter Anmeldung, manuelle Aktualisierung und IP-Eingabe. Wiedererkennung anhand Geräte-ID (MAC als Fallback), nicht IP. Vor jedem Schaltbefehl wird die Identität geprüft.
- Tapo-Nickname wird übernommen; eigener Name, Raum, mehrere Gruppen und Rufnamen lokal persistent. Räume und Gruppen werden über die Bearbeiten-Dialoge einer Lampe angelegt.
- Einzelne Lampen, Räume, Gruppen und alle Lampen schalten; Helligkeit, Farbe und Weißtemperatur. Bis zu vier parallele Geräteverbindungen, Status und Teilfehler pro Befehl.
- Offline-Status ist eine Momentaufnahme. Bei wechselnder IP während der Nutzung aktualisieren; keine dauerhafte Hintergrundüberwachung.
- Rufnamen sind zunächst nur gespeichert; Sprachsteuerung folgt. Noch kein Import der Tapo-Raumstruktur.
- Teststand 0.1.0: Nutzer bestätigte Discovery, Login, Status, Ein/Aus, Helligkeit, RGB und Weißtemperatur an L530 HW 1.0 FW 1.3.1. Neue Geräteverwaltung noch nicht am echten Gerät getestet.

## 0.1.0 – technischer Prototyp
- UDP-Gerätesuche (ältere Tapo-Discovery), alternativ lokale IPv4-Adresse eingeben.
- Lokale KLAP v1/v2-Verbindung mit eigenen Tapo-Zugangsdaten; Status, Ein/Aus, Helligkeit, Farbe und Farbtemperatur.
- Zugangsdaten werden in dieser Version nur im Arbeitsspeicher gehalten. Keine Cloud-Übertragung durch die App.
- Ältere AES- und neuere TPAP-Transporte sind noch nicht implementiert.
- Keine Sprachsteuerung in 0.1.0. Hotword später exakt „Bärenhöhle“, Aktivierungston im Enterprise-Stil (eigener Klang), Fehler: drei kurze Töne. Raffstores vorerst ausgeschlossen.

## Release / Updates
Dauerhafte applicationId: `de.sschermer.homehub`. Für jedes neue Release versionCode in app/build.gradle erhöhen und versionName aktualisieren. Signaturschlüssel niemals wechseln oder veröffentlichen.

Einmalig auf dem eigenen PC mit JDK (keytool) und GitHub CLI (gh): `gh auth login`, danach `powershell -ExecutionPolicy Bypass -File scripts/setup-signing.ps1`. Das Skript legt einen neuen PKCS12-Keystore im Benutzerverzeichnis an und lädt die beiden Secrets hoch. Passwort sicher aufbewahren und Keystore extern sichern. Kein Debug-APK als reguläre Version installieren.

Alternativ die Secrets HOMEHUB_KEYSTORE_BASE64 (Base64 des PKCS12-Keystores) und HOMEHUB_KEYSTORE_PASSWORD über Repository Settings > Secrets and variables > Actions eintragen. Schlüsselalias: homehub; Schlüssel- und Store-Passwort identisch.

Unter Actions > Android release > Run workflow (main) wird die signierte APK gebaut, geprüft und direkt im GitHub Release abgelegt. Keine Actions-Artefakte. Push auf main mit [release] in der Commit-Nachricht stößt ein signiertes Release an, sonst nur den Prüfbuild.

Technische Protokollreferenz: https://github.com/python-kasa/python-kasa (insbesondere KLAP und UDP discovery); eigenständige Java-Implementierung.
