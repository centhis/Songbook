// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type

internal fun AppCompatActivity.setSongbookContent(root: View) {
    setContentView(root)
    // In edge-to-edge mode AppCompat includes the action bar in the insets it
    // dispatches to the content frame. The window's raw insets omit that bar.
    val content = requireViewById<View>(android.R.id.content)
    ViewCompat.setOnApplyWindowInsetsListener(content) { frame, insets ->
        val safe = insets.getInsets(Type.systemBars() or Type.displayCutout() or Type.ime())
        frame.setPadding(safe.left, safe.top, safe.right, safe.bottom)
        insets
    }
}
