# Call Alarm

![Call Alarm](banner/call-alarm-banner.png)

Version 0.1 · Entwickler / developer: **DM2HEY**

**Download:** [Releases](https://github.com/DM2HEY/Call_Alarm/releases)

## Deutsch

*Prüfung bestanden, warten auf das Rufzeichen – Call Alarm hilft.*

Call Alarm ist eine Android-App für Funkamateure, die auf ein Wunschrufzeichen warten.
Bis zu **6 Rufzeichen** (DA bis DR, z. B. DL*ABC) werden
**einmal pro Stunde im Hintergrund** im Rufzeichenverzeichnis der Bundesnetzagentur abgefragt.

* Leeres Suchergebnis: Es steht nur der Zeitpunkt da („Letzte Prüfung vor … h“).
* Rufzeichen **freigegeben**: **Alarmton** (Nebelhorn) und **Benachrichtigung**. Die Anzeige wechselt auf
  „Freigegeben am …“, die Überwachung dieses Rufzeichens endet (Knopf „Erneut überwachen“).
* **Eigene Töne** in den Einstellungen: Nebelhorn, Schiffshorn, Sirene, Alarmton des Geräts oder eine eigene Audiodatei.
* **Designs** wie im QRZ Viewer: Wie Android, Hell, Dunkel, Neon O, Konsole (Star Trek NG), Gamer.
* **Update in der App:** Ist eine neue Version auf GitHub veröffentlicht, lädt die App die APK nach Bestätigung selbst
  herunter und startet die Installation.
* **QRZ Viewer:** Verlinkung zum Schwesterprogramm, das sich direkt aus der App laden lässt.

Voraussetzung: Android 8.0 oder neuer.

**Hinweise zur Hintergrundprüfung:** Android kann stündliche Prüfungen im Ruhezustand verschieben. Unter
*Einstellungen > Hintergrund* lassen sich Benachrichtigungen erlauben und die Akku-Optimierung ausschalten.
Der Alarmton läuft über die Alarmlautstärke des Geräts.

**Bauen:** Ordner in Android Studio öffnen (Gradle 9.5.1, Android-Plugin 8.13.2, Angebote zum Upgrade nicht annehmen),
dann *Build > Build APK(s)*. Ergebnis: `app/build/outputs/apk/debug/CallAlarm-0.1-debug.apk`.
Ohne Android Studio baut GitHub Actions die APK (Reiter *Actions*, Artefakt `CallAlarm-apk`).

**Neue Version veröffentlichen:** Versionsnummer in `app/build.gradle` (`versionName`, `versionCode`, `archivesName`) und in
`Core.java` (`VERSION`) erhöhen, bauen, unter *Releases* ein Tag wie `v0.2` anlegen und die APK anhängen.
Das Repository muss öffentlich sein, damit die Updateprüfung funktioniert (voreingestellt: `DM2HEY/Call_Alarm`).

**Signatur:** Updates lassen sich nur über die installierte App installieren, wenn beide APKs mit demselben Schlüssel
signiert sind. Release-APKs deshalb immer auf demselben Rechner bauen. APKs aus GitHub Actions haben bei jedem Lauf
einen anderen Schlüssel und taugen nicht für Updates über eine mit Android Studio gebaute App.

| Ordner | Inhalt |
|---|---|
| `app/` | Android-App (Java, Oberfläche als WebView wie im QRZ Viewer) |
| `banner/` | Werbebanner und Skript |
| `logo/` | Symbol |

## English

*Exam passed, waiting for the callsign – Call Alarm helps.*

Call Alarm is an Android app for radio amateurs waiting for a wished-for callsign. It checks up to **6 German
callsigns** (DA to DR) **once per hour in the background** against the Bundesnetzagentur callsign directory.
An empty result only shows a timestamp ("last check … h ago"). Once a callsign is **released** ("freigegeben"), the app
plays an **alarm sound** (foghorn by default, own sounds selectable) and posts a **notification**; the entry then shows
"Freigegeben am …" (released on). Themes, settings and the in-app updater are taken over from QRZ Viewer: when a new
release is available the app downloads the APK itself after confirmation. A link lets you download QRZ Viewer directly.
Requires Android 8.0+. The user interface is in German.

Build: open the folder in Android Studio and choose *Build > Build APK(s)*, or use the GitHub Actions workflow.
Publish a new version: raise the version numbers, build, create a tag such as `v0.2` under *Releases* and attach the APK.
Sign all release APKs with the same key, otherwise in-app updates cannot be installed.
