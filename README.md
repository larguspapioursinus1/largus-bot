# Largus

A majordomo for Android 13 and later: conversation by voice, mail, background recording, and deciphering of recordings and videos.

| Part | Where it runs |
|---|---|
| Quick Settings tile, background recording (`DutyTile`, `StartActivity`, `DutyService`) | phone |
| Speech to text (`Transcriber`), facts from text (`Extract`), orders (`Commands`, `Store`) | phone |
| Live interpreter with its own tile (`LiveTile`, `LiveService`, `Utterance`, `Interpreter`) | phone, and Google for the translation |
| Unread mail, read-only over IMAP (`Imap`, `MailJob`) | phone to the mailbox |
| Conversation, looking at video, his voice (`Gemini`, `Brain`, `Voice`) | Google, only with a key set in the app |

The interpreter first says that it is a computer voice and that the words go to Google. Android gives an app silence during a phone call on the same phone, so a call has to be on another phone, on speaker.

Recording always shows in the notification and by Android's microphone dot. The sound is deleted once it is text. No key or password belongs in this repository: they are typed into the app and locked with the phone's Keystore.

Field test (`FieldTest`): tap it in the app. It tries the microphone, recognition, the key, translation and the mailbox on the phone itself, and gives a report without private data.

Build: each push to `main` runs the tests and puts `Largus.apk` under Releases. Local: `gradle testDebugUnitTest assembleDebug` with JDK 17 and Android SDK 34.
