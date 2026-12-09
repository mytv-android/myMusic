package com.github.mytv.music.widget

import android.appwidget.AppWidgetManager
import android.content.Context

internal object WidgetSystem {
    fun manager(context: Context): AppWidgetManager? = AppWidgetManager.getInstance(context)

    fun isAvailable(context: Context): Boolean = manager(context) != null
}
