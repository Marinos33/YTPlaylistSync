package com.marinos33.ytplaylistsync.common

import android.content.Context
import android.net.ConnectivityManager

fun isOnMobileData(context: Context): Boolean =
    context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
