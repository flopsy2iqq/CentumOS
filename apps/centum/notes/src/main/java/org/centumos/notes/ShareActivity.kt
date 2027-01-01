package org.centumos.notes

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/** The door for other apps. It passes on only what a new note needs. */
class ShareActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val out = Intent(this, EditActivity::class.java)
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            out.action = intent.action
            out.putExtra(Intent.EXTRA_SUBJECT, intent.getStringExtra(Intent.EXTRA_SUBJECT))
            out.putExtra(Intent.EXTRA_TEXT, intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
            val uris = if (intent.action == Intent.ACTION_SEND_MULTIPLE) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            // Only files that the other app really lends. An address of our own provider would hand out old notes.
            val lent = uris.filter { it.scheme == "content" && it.authority != "$packageName.files" }
            if (intent.action == Intent.ACTION_SEND_MULTIPLE) out.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(lent)) else lent.firstOrNull()?.let { out.putExtra(Intent.EXTRA_STREAM, it) }
            out.clipData = intent.clipData
            out.addFlags(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(out)
        finish()
    }
}
