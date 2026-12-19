plugins { id("com.android.application") }

val legalFiles = tasks.register<Sync>("copyLicenses") {
    from(rootProject.projectDir) {
        include("LICENSE", "THIRD-PARTY.md", "THIRD-PARTY-APACHE-2.0.txt")
    }
    into(layout.buildDirectory.dir("generated/licenses"))
}

android {
    namespace = "dev.biliquiet.module"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    buildFeatures { buildConfig = true }
    defaultConfig {
        applicationId = "dev.biliquiet.module"
        minSdk = 28
        targetSdk = 36
        versionCode = 120
        versionName = "1.2.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").assets.directories.add("build/generated/licenses")
    packaging { resources { merges += "META-INF/xposed/*" } }
}
dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
}

tasks.named("preBuild") { dependsOn(legalFiles) }
