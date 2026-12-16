import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val fmpApiKey: String = (localProps.getProperty("fmp.apiKey") ?: System.getenv("FMP_API_KEY") ?: "").trim()
val stockFeedUrl: String = (localProps.getProperty("stocks.feedUrl") ?: System.getenv("STOCK_FEED_URL") ?: "").trim()
val trackRecordUrl: String = (localProps.getProperty("stocks.trackRecordUrl") ?: System.getenv("TRACK_RECORD_URL") ?: "").trim()

android {
    namespace = "com.tradeadvise.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tradeadvise.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        vectorDrawables { useSupportLibrary = true }

        // Swap USE_MOCK_WATCHLIST to false and point the base URL at a live backend
        // that serves GET v1/watchlist/daily?date=yyyy-MM-dd (see WatchlistApi).
        buildConfigField("String", "WATCHLIST_BASE_URL", "\"https://api.example.com/\"")
        buildConfigField("boolean", "USE_MOCK_WATCHLIST", "true")
        // With USE_MOCK_WATCHLIST: live crypto (Binance/Bitget, no key) and, when an FMP key is set,
        // the live US top 200 (Financial Modeling Prep). Bursa stays on sample data.
        buildConfigField("boolean", "USE_LIVE_DATA", "true")

        // FMP key from local.properties (fmp.apiKey=...) or the FMP_API_KEY env var; never committed.
        // Note: anything compiled into an APK can be extracted by whoever has the APK.
        buildConfigField("String", "FMP_API_KEY", "\"$fmpApiKey\"")
        // Daily Bursa + US feed published by .github/workflows/stock-feed.yml (stocks.feedUrl=...).
        buildConfigField("String", "STOCK_FEED_URL", "\"$stockFeedUrl\"")
        // Buy-setup track record from .github/workflows/rank-check.yml (stocks.trackRecordUrl=...).
        // Blank: derived from the feed URL (same repo, history branch); see TrackRecordParser.resolveUrl.
        buildConfigField("String", "TRACK_RECORD_URL", "\"$trackRecordUrl\"")
    }

    signingConfigs {
        // CI signs with the developer's debug key (see .github/workflows/debug-apk.yml) so its APKs
        // install over locally built ones. Unset locally: the standard ~/.android/debug.keystore.
        getByName("debug") {
            System.getenv("DEBUG_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }?.let { path ->
                storeFile = file(path)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get()
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.work.runtime.ktx)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
