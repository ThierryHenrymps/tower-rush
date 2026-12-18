plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Chave pública de licenciamento do Play Console (gradle.properties). Sem ela o app não vende.
val playLicenseKey = providers.gradleProperty("towerrush.playLicenseKey").getOrElse("").trim()

android {
    namespace = "com.henry.towerrush"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.henry.towerrush"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

        buildConfigField("String", "PLAY_LICENSE_KEY", "\"$playLicenseKey\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Itens premium exigem compra também no debug. Só para conferir o visual nas partidas:
            // ./gradlew assembleDebug -Ptowerrush.premiumPreview=true (não registra posse).
            val preview = providers.gradleProperty("towerrush.premiumPreview").getOrElse("false").toBoolean()
            buildConfigField("boolean", "PREMIUM_PREVIEW_UNLOCK", "$preview")
            buildConfigField("String", "REWARDED_AD_UNIT_ID", "\"ca-app-pub-3940256099942544/5224354917\"")
            buildConfigField("String", "INTERSTITIAL_AD_UNIT_ID", "\"ca-app-pub-3940256099942544/1033173712\"")
            manifestPlaceholders["admob_app_id"] = "ca-app-pub-3940256099942544~3347511713"
        }
        release {
            optimization {
                enable = false
            }
            // Em produção, skins premium só são liberadas por compra verificada.
            buildConfigField("boolean", "PREMIUM_PREVIEW_UNLOCK", "false")
            buildConfigField("String", "REWARDED_AD_UNIT_ID", "\"ca-app-pub-8068625672174694/6547556342\"")
            buildConfigField("String", "INTERSTITIAL_AD_UNIT_ID", "\"ca-app-pub-8068625672174694/8327541871\"")
            manifestPlaceholders["admob_app_id"] = "ca-app-pub-8068625672174694~2799883020"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("com.google.android.gms:play-services-ads:23.1.0")
    implementation("com.android.billingclient:billing:9.2.1")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}