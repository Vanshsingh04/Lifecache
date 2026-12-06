# Privacy

- No INTERNET permission: the app cannot send data off the phone.
- All signals are stored in app-private SQLite. Android backup is disabled.
- Permissions are requested per source and each one is optional; demo mode needs none.
- "Delete all ingested device data" on the Sources screen clears the database.
- Optional biometric or device-credential app lock.
- Voice dictation uses Android's speech recognizer, which belongs to the system. LifeCache requests offline
  recognition, but whether it runs offline depends on the phone's installed speech pack.
- Chat capture reads notification text only from a fixed list of messaging apps.
