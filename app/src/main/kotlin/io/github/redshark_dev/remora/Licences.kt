package io.github.redshark_dev.remora

import androidx.annotation.RawRes

enum class Licence(val title: String, @param:RawRes val text: Int) {
    Apache("Apache License 2.0", R.raw.apache_2),
    Gpl("GNU General Public License 3.0", R.raw.gpl_3),
    ByNcSa("Creative Commons BY-NC-SA 4.0", R.raw.cc_by_nc_sa_4),
}

/** Work of others in this app. */
class Work(val name: String, val notice: String, val licence: Licence = Licence.Apache)

val works = listOf(
    Work("Accompanist", "Copyright The Android Open Source Project"),
    Work("Android Jetpack", "Copyright The Android Open Source Project"),
    Work("Coil", "Copyright Coil Contributors"),
    Work("Compose Multiplatform", "Copyright JetBrains s.r.o. and contributors"),
    Work("Guava", "Copyright The Guava Authors"),
    Work("JetBrains Java Annotations", "Copyright JetBrains s.r.o."),
    Work("JSpecify", "Copyright The JSpecify Authors"),
    Work("Kotlin", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors"),
    Work("Kotlin coroutines", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors"),
    Work("Kotlin serialization", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors"),
    Work("Okio", "Copyright Square, Inc."),
    Work("SponsorBlock", "The parts to skip are data from https://sponsor.ajay.app, by its viewers", Licence.ByNcSa),
    Work("Swipeable.kt", "Adapted from Swipeable.kt of Diffusion, commit 8a17b393fdc5109a283834b4eac6cdae5c973c5b. Copyright (C) 2024-2026 Leonhard Weiler", Licence.Gpl),
)

/** Without the line breaks and indents that fit it to 80 columns. */
fun paragraphs(text: String) = text.split(Regex("\n\\s*\n")).map { it.trim().replace(Regex("\\s+"), " ") }.filter(String::isNotEmpty)
