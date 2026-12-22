package io.github.lordofpolls.shellwave.di

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.github.lordofpolls.shellwave.platform.AndroidSafLauncher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * [AndroidSafLauncher] backed by `MainActivity`'s ActivityResultRegistry (T043):
 * SAF pickers must be launched from an Activity, so the platform file-transfer
 * implementation in `:shared-core` receives this bridge at activity creation
 * (registration happens in the constructor, before STARTED, as required).
 */
class AndroidSafLauncherImpl(activity: ComponentActivity) : AndroidSafLauncher {

    private val openMultiple = activity.registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> pendingOpen?.let { cont -> if (cont.isActive) cont.resume(uris.orEmpty()) }; pendingOpen = null }

    private val openSingle = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingOpen?.let { cont -> if (cont.isActive) cont.resume(listOfNotNull(uri)) }; pendingOpen = null }

    private val createDoc = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> pendingCreate?.let { cont -> if (cont.isActive) cont.resume(uri) }; pendingCreate = null }

    @Volatile private var pendingOpen: kotlinx.coroutines.CancellableContinuation<List<Uri>>? = null
    @Volatile private var pendingCreate: kotlinx.coroutines.CancellableContinuation<Uri?>? = null

    override suspend fun openDocuments(multiple: Boolean): List<Uri> =
        suspendCancellableCoroutine { cont ->
            pendingOpen = cont
            cont.invokeOnCancellation { pendingOpen = null }
            if (multiple) {
                openMultiple.launch(arrayOf("*/*"))
            } else {
                openSingle.launch(arrayOf("*/*"))
            }
        }

    override suspend fun createDocument(displayName: String): Uri? =
        suspendCancellableCoroutine { cont ->
            pendingCreate = cont
            cont.invokeOnCancellation { pendingCreate = null }
            createDoc.launch(displayName)
        }
}
