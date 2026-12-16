package com.arend.freedom.core

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri

/** Runs before any activity: gives the core library the application context. Serves no data. */
class FreedomInit : ContentProvider() {
    override fun onCreate(): Boolean {
        FreedomStorage.appContext = context?.applicationContext
        return true
    }

    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
