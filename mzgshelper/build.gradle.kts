
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("maven-publish")
}

 
android {
    namespace = "com.mzgs.helper"
    compileSdk = 37

    defaultConfig {
        minSdk = 24

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    publishing {
        singleVariant("release") {
            // Disable sources jar to avoid issues with dependencies that don't provide sources
            // withSourcesJar()
            withJavadocJar()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}



dependencies {
    // AndroidX Core
    implementation("androidx.core:core-ktx:1.19.1")
    
    // Compose
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.runtime:runtime")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")

    // Firebase
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-analytics")

    // AdMob (exposed to consuming modules)
    api("com.google.android.gms:play-services-ads:25.6.0")

    // AppLovin MAX Mediation Adapters
    

    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    
    // Google Play Services
    implementation("com.google.android.play:review:2.0.2")
    implementation("com.android.installreferrer:installreferrer:2.2")
    implementation("com.applovin:applovin-sdk:13.7.1")


    // Testing
    testImplementation("junit:junit:4.13.2")
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                
                groupId = "com.github.mzgs"
                artifactId = "mzgshelper"
                version = "3.3"
                
                pom {
                    name.set("MzgsHelper")
                    description.set("Android helper library for AdMob and AppLovin integration")
                    url.set("https://github.com/mzgs/Mzgs-Android-Helper")
                    
                    licenses {
                        license {
                            name.set("The Apache License, Version 2.0")
                            url.set("http://www.apache.org/licenses/LICENSE-2.0.txt")
                        }
                    }
                    
                    developers {
                        developer {
                            id.set("mzgs")
                            name.set("Mustafa Zengin")
                        }
                    }
                    
                    scm {
                        connection.set("scm:git:github.com/mzgs/Mzgs-Android-Helper.git")
                        developerConnection.set("scm:git:ssh://github.com/mzgs/Mzgs-Android-Helper.git")
                        url.set("https://github.com/mzgs/Mzgs-Android-Helper/tree/main")
                    }
                }
            }
        }
    }
}
