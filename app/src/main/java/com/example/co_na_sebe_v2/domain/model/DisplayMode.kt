package com.example.co_na_sebe_v2.domain.model

enum class DisplayMode {
    MINIMAL,
    DETAILED;

    companion object {
        fun fromStoredName(name: String?): DisplayMode {
            return entries.firstOrNull { it.name == name } ?: DETAILED
        }
    }
}
