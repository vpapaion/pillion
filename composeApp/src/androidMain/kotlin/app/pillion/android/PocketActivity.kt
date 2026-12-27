package app.pillion.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible step behind the "Black screen" notification button. An activity, unlike a service
 * intent, also closes the notification shade; then it finishes, returning to the shared app.
 */
class PocketActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PocketScreen.allowed(this)) {
            runCatching { startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_POCKET)) }
        } else {
            AppPermissions.open(this)
        }
        finish()
    }
}
