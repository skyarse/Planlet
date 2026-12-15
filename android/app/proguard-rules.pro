# Keep Room entities, DAOs, and generated implementations
-keep class io.github.skyarse.planlet.data.** { *; }

# Keep WorkManager worker and ViewModel reflective constructors
-keep class io.github.skyarse.planlet.sync.SyncWorker { <init>(...); }
-keep class io.github.skyarse.planlet.ui.PlanletViewModel { <init>(android.app.Application); }

# Suppress harmless optional-dependency warnings from OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
