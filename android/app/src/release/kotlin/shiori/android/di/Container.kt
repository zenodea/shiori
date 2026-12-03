package shiori.android.di

import android.content.Context

fun createContainer(context: Context): AppContainer = RealContainer(context.applicationContext)
