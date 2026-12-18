import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kartopelka"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "uk"
        baseUrl = "https://kartopelka.fun"
    }

    deeplink {
        path("/comics/..*")
        path("/publications/..*")
    }
}
