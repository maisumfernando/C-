package com.fernandogodinho.teclado.core

/**
 * Public project locations. All of them go through github.com, which keeps answering with a
 * redirect if the repository is renamed one day.
 */
object ProjectInfo {
    const val GITHUB_OWNER = "maisumfernando"
    const val SOURCE_CODE = "https://github.com/$GITHUB_OWNER/fg-teclado"

    /** Page of the newest version, with the APK. */
    const val DOWNLOAD_PAGE = "$SOURCE_CODE/releases/latest"

    /** Number and notes of the newest version, attached to each release. */
    const val VERSION_URL = "$SOURCE_CODE/releases/latest/download/versao.json"

    /** Models added after this version of the app was built (validated and size-limited). */
    const val CATALOG_URL = "$SOURCE_CODE/raw/main/catalog/models.json"

    /** Pix key for voluntary contributions (shown in the app and on the website). */
    const val PIX_KEY = "fjgs@outlook.com"
}
