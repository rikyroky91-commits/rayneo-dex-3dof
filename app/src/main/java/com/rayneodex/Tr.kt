package com.rayneodex

import java.util.Locale

/** Testo per chi usa l'app: italiano sui telefoni in italiano, inglese su tutti gli altri. */
fun tr(it: String, en: String): String = if (Locale.getDefault().language == "it") it else en
