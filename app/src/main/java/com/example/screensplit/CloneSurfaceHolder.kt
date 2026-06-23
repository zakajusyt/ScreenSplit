package com.example.screensplit

import android.view.Surface

object CloneSurfaceHolder {
    @Volatile var surface: Surface? = null
    @Volatile var width: Int = 0
    @Volatile var height: Int = 0
}
