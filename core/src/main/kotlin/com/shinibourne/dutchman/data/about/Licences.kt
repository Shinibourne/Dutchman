package com.shinibourne.dutchman.data.about

import com.shinibourne.dutchman.AppConfig

/** One shipped component. [asset] is its licence text under `assets/licenses/`. */
data class Licence(val name: String, val holder: String, val licence: String, val asset: String)

/**
 * Everything in the APK: the libraries of app/build.gradle.kts, what they bring along, and the fonts. What is inside
 * the two native libraries was read from the symbols of the libvlc.so and libtorrent4j.so that ship (LibVLC 3.7.6,
 * libtorrent4j 2.1.0-39): check again when either is updated.
 */
object Licences {
    private const val AOSP = "The Android Open Source Project"
    private const val SQUARE = "Square, Inc."

    private fun apache(name: String, holder: String) = Licence(name, holder, "Apache License 2.0", "Apache-2.0.txt")
    private fun ofl(name: String, holder: String, asset: String) =
        Licence(name, holder, "SIL Open Font License 1.1", asset)

    private fun gpl(name: String, holder: String) = Licence(name, holder, "GNU GPL 2 or later", "GPL-2.0.txt")
    private fun lgpl(name: String, holder: String) = Licence(name, holder, "GNU LGPL 2.1 or later", "LGPL-2.1.txt")
    private fun lgpl3(name: String, holder: String) = Licence(name, holder, "GNU LGPL 3 or later", "LGPL-3.0.txt")
    private fun bsd(name: String, holder: String, asset: String) = Licence(name, holder, "BSD License", asset)

    /** Of the app this runs in. */
    val all: List<Licence> get() = if (AppConfig.phone) phone else pc

    val phone: List<Licence> = listOf(
        Licence("Dutchman (this app)", "Shinibourne", "GNU GPL 3", "GPL-3.0.txt"),
        apache("AndroidX Core KTX", AOSP),
        apache("AndroidX Lifecycle", AOSP),
        apache("AndroidX Activity Compose", AOSP),
        apache("Jetpack Compose (UI, Graphics, Tooling)", AOSP),
        apache("Compose Material 3", AOSP),
        apache("AndroidX Navigation Compose", AOSP),
        apache("AndroidX Media", AOSP),
        apache("AndroidX Media3 (ExoPlayer, UI)", AOSP),
        apache("AndroidX DataStore", AOSP),
        apache("Other AndroidX libraries", AOSP),
        apache("Guava", "The Guava Authors"),
        apache("Retrofit and Moshi converter", SQUARE),
        apache("Moshi", SQUARE),
        apache("OkHttp and logging interceptor", SQUARE),
        apache("Okio", SQUARE),
        apache("Coil", "Coil Contributors"),
        apache("Kotlin standard library and reflection", "JetBrains s.r.o. and respective authors and developers"),
        apache("kotlinx.coroutines", "JetBrains s.r.o. and contributors"),
        Licence("libtorrent4j", "Alden Torres", "MIT License", "MIT-libtorrent4j.txt"),
        Licence("libtorrent", "Arvid Norberg", "BSD 3-Clause License", "BSD-3-Clause-libtorrent.txt"),
        Licence("Boost", "Boost contributors", "Boost Software License 1.0", "BSL-1.0.txt"),
        apache("OpenSSL", "The OpenSSL Project Authors"),
        bsd("try_signal", "Arvid Norberg", "trysignal.txt"),
        Licence("libdatachannel", "Paul-Louis Ageneau", "Mozilla Public License 2.0", "MPL-2.0.txt"),
        Licence("libjuice", "Paul-Louis Ageneau", "Mozilla Public License 2.0", "MPL-2.0.txt"),
        bsd("usrsctp", "Randall Stewart and Michael Tuexen", "usrsctp.txt"),
        bsd("libSRTP", "Cisco Systems, Inc.", "libsrtp.txt"),
        Licence("plog", "Sergey Podobry", "MIT License", "plog.txt"),

        // LibVLC itself is LGPL; the build VideoLAN publishes also contains the GPL parts listed right below it.
        Licence("LibVLC for Android", "VLC authors and VideoLAN", "GNU LGPL 2.1 or later, with GPL parts", "LGPL-2.1.txt"),
        gpl("x264", "x264 project"),
        gpl("libdvdcss", "VideoLAN"),
        gpl("libdvdread", "libdvdread authors and VideoLAN"),
        gpl("libdvdnav", "libdvdnav authors and VideoLAN"),
        gpl("libpostproc", "Michael Niedermayer and FFmpeg developers"),
        gpl("ZVBI", "Michael H. Schimek and ZVBI authors"),
        lgpl("FFmpeg", "FFmpeg developers"),
        lgpl("GnuTLS", "Free Software Foundation and GnuTLS authors"),
        lgpl("GNU Libtasn1", "Free Software Foundation"),
        lgpl("Libgcrypt", "Free Software Foundation and g10 Code GmbH"),
        lgpl("Libgpg-error", "g10 Code GmbH"),
        lgpl("GNU libiconv", "Free Software Foundation"),
        lgpl3("Nettle", "Niels Möller and contributors"),
        lgpl3("GNU MP", "Free Software Foundation"),
        lgpl3("LIVE555 Streaming Media", "Live Networks, Inc."),
        lgpl("TagLib", "Scott Wheeler and TagLib contributors"),
        lgpl("libbluray", "libbluray authors and VideoLAN"),
        lgpl("libudfread", "VLC authors and VideoLAN"),
        lgpl("libebml", "Matroska.org"),
        lgpl("libmatroska", "Matroska.org"),
        lgpl("libdvbpsi", "VideoLAN"),
        lgpl("libsmb2", "Ronnie Sahlberg"),
        lgpl("libnfs", "Ronnie Sahlberg"),
        lgpl("libdsm", "VideoLabs"),
        lgpl("libmicrodns", "VideoLabs"),
        lgpl("libplacebo", "Niklas Haas"),
        lgpl("libspatialaudio", "Aristotel Digenis and Videolabs"),
        lgpl("libshout", "Icecast team and Xiph.Org Foundation"),
        lgpl("mpg123", "Michael Hipp and the mpg123 project"),
        lgpl("LAME", "The LAME Project"),
        lgpl("TwoLAME", "The TwoLAME Project"),
        lgpl("SoX Resampler", "Rob Sykes"),
        lgpl("FluidLite", "Peter Hanappe and others"),
        lgpl("Game Music Emu", "Shay Green"),
        lgpl("GNU FriBidi", "FriBidi authors"),
        bsd("dav1d", "VideoLAN and dav1d authors", "dav1d.txt"),
        bsd("libaom", "Alliance for Open Media", "aom.txt"),
        bsd("libvpx", "The WebM Project authors", "libvpx.txt"),
        bsd("Opus", "Xiph.Org Foundation and others", "opus.txt"),
        bsd("Speex", "Xiph.Org Foundation and others", "speex.txt"),
        bsd("Vorbis", "Xiph.Org Foundation", "vorbis.txt"),
        bsd("Theora", "Xiph.Org Foundation", "theora.txt"),
        bsd("Ogg", "Xiph.Org Foundation", "ogg.txt"),
        bsd("FLAC", "Josh Coalson and Xiph.Org Foundation", "flac.txt"),
        bsd("OpenJPEG", "Université catholique de Louvain and others", "openjpeg.txt"),
        bsd("libssh2", "libssh2 project", "ssh2.txt"),
        bsd("libarchive", "Tim Kientzle and others", "archive.txt"),
        bsd("Protocol Buffers", "Google Inc.", "protobuf.txt"),
        bsd("libmysofa", "Symonics GmbH, Christian Hoene", "mysofa.txt"),
        bsd("librist", "VideoLAN and librist authors", "librist.txt"),
        bsd("LZ4", "Yann Collet", "lz4.txt"),
        Licence("libass", "libass contributors", "ISC License", "ass.txt"),
        Licence("HarfBuzz", "HarfBuzz authors", "Old MIT License", "harfbuzz.txt"),
        Licence("FreeType", "The FreeType Project", "FreeType License", "freetype.txt"),
        Licence("Fontconfig", "Keith Packard and others", "MIT-style License", "fontconfig.txt"),
        Licence("libpng", "The PNG Reference Library Authors", "libpng License", "png.txt"),
        Licence("libjpeg-turbo", "The libjpeg-turbo Project and IJG", "IJG and BSD Licenses", "libjpeg-turbo.txt"),
        Licence("libxml2", "Daniel Veillard", "MIT License", "xml2.txt"),
        Licence("Lua", "Lua.org, PUC-Rio", "MIT License", "lua.txt"),
        Licence("zlib", "Jean-loup Gailly and Mark Adler", "zlib License", "zlib.txt"),
        Licence("GSM 06.10", "Jutta Degener and Carsten Bormann", "libgsm License", "gsm.txt"),
        Licence("libmodplug", "ModPlug authors", "Public domain", "modplug.txt"),

        ofl("Inter font", "The Inter Project Authors", "Inter-OFL.txt"),
        ofl("Space Grotesk font", "The Space Grotesk Project Authors", "SpaceGrotesk-OFL.txt"),
        ofl("Pirata One font", "Rodrigo Fuenzalida and Nicolas Massi", "PirataOne-OFL.txt")
    )

    private val phoneOnly = setOf(
        "AndroidX Core KTX", "AndroidX Activity Compose", "AndroidX Media", "AndroidX Media3 (ExoPlayer, UI)", "Guava", "LibVLC for Android"
    )

    /**
     * VLC for PC is made of nearly the same libraries. Their own texts are next to it in the app's folder, put there by
     * desktop/scripts/vlc-linux.sh, or by VLC's makers on Windows.
     */
    val pc: List<Licence> = phone.filterNot { it.name in phoneOnly }.flatMap {
        if (it.name != "libtorrent4j") listOf(it) else listOf(
            apache("Compose Multiplatform", "JetBrains s.r.o. and contributors"),
            apache("Skiko", "JetBrains s.r.o. and contributors"),
            bsd("Skia", "Google Inc.", "skia.txt"),
            apache("Java Native Access (JNA)", "Timothy Wall and others"),
            Licence("vlcj", "Caprica Software Limited", "GNU GPL 3 or later", "GPL-3.0.txt"),
            Licence("VLC", "VLC authors and VideoLAN", "GNU LGPL 2.1 or later, with GPL parts", "LGPL-2.1.txt"),
            Licence("OpenJDK (Eclipse Temurin)", "Oracle and others", "GNU GPL 2, with the Classpath Exception", "GPL-2.0.txt"),
            Licence("kXML 2", "Stefan Haustein", "MIT License", "kxml.txt"),
            it
        )
    }
}
