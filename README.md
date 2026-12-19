# Screen Audio MP3

Registra in diretta l’audio riprodotto dal telefono. Richiede Android 10 o successivo.

[Scarica Screen-Audio-MP3.apk](https://raw.githubusercontent.com/francescoautore/Screen-Audio-mp3/main/Screen-Audio-MP3.apk)

1. Apri l’app e tocca **Aggiungi ai pulsanti rapidi**. Se preferisci, aggiungi **Audio MP3** modificando direttamente il pannello rapido.
2. Tocca **Audio MP3** dal menu a tendina. La prima volta, autorizza l’app a comparire sopra le altre app. Il menu flottante ha tre pulsanti: **Registra**, **Stop** e **Chiudi**.
3. Tocca **Registra** quando sei pronto e conferma la richiesta di Android. Il video resta nell’app in cui lo stai riproducendo. **Chiudi** nasconde i comandi lasciando proseguire una registrazione attiva.
4. Tocca **Stop**, inserisci un nome e premi **Salva**. L’MP3 stereo si trova nella cartella **Download** e si può aprire o condividere dall’app. Premi **Ascolta** per riascoltare l’audio o **Elimina** per scartarlo prima di salvare. Se tocchi **Dopo**, puoi riprendere il salvataggio dall’app, dalla notifica o dal menu flottante. Puoi anche eliminare l’ultimo MP3 salvato dalla schermata principale.

Android richiede il consenso a ogni nuova registrazione. Alcune app bloccano la cattura dell’audio.

## Compilazione

Servono un JDK, Android SDK Platform 35, Build Tools 35.0.0, Python 3 e curl. Imposta `ANDROID_SDK_ROOT` e lancia `./build.sh`. Lo script scarica Jump3r 1.0.5 da Maven Central, lo usa come codificatore MP3 e include i sorgenti della libreria e la licenza LGPL 2.1 nell’APK.

Per firmare l’APK imposta `SCREEN_AUDIO_KEYSTORE`, `SCREEN_AUDIO_KEY_ALIAS` e `SCREEN_AUDIO_KEY_PASSWORD`. Conserva lo stesso keystore per gli aggiornamenti. Se omesso, lo script crea un keystore locale di sviluppo in `build/`.

## Codificatore MP3

Jump3r è il port Java di LAME di Ken Händel, mantenuto da Vadym Vikulin e Hanns Holger Rutz. Il codice del codificatore è disponibile nel [pacchetto sorgente](https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5-sources.jar) e negli asset dell’APK. Lo script permette di ricompilare l’app con una versione sostitutiva della libreria impostando `SCREEN_AUDIO_MP3_JAR` e `SCREEN_AUDIO_MP3_SOURCES`.
