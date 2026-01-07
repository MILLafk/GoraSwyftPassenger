package com.gora.swyft.passenger.util

import android.content.Context
import android.widget.Toast

fun Context.toast(msg: String?) {
    if (msg.isNullOrBlank()) return
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}