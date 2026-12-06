# The engine is plain Kotlin and enums are read back by name from SQLite (SignalType.valueOf).
-keep class com.lifecache.engine.** { *; }
-keepclassmembers enum * { *; }
# Notification listener and WorkManager worker are instantiated by the system by class name.
-keep class com.lifecache.ingest.MessageListener { *; }
-keep class com.lifecache.ingest.LocationLogger { *; }
