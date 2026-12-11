package de.autosugar.car

import android.content.Context
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** One-shot read of whether Android Auto (projection) is connected right now. */
object CarConnectionProbe {
    suspend fun isConnected(context: Context): Boolean = withContext(Dispatchers.Main) {
        val live = CarConnection(context.applicationContext).type
        val type = withTimeoutOrNull(2_000L) {
            suspendCancellableCoroutine { cont ->
                val observer = object : Observer<Int> {
                    override fun onChanged(value: Int) {
                        live.removeObserver(this)
                        if (cont.isActive) cont.resume(value)
                    }
                }
                live.observeForever(observer)
                cont.invokeOnCancellation { live.removeObserver(observer) }
            }
        }
        type == CarConnection.CONNECTION_TYPE_PROJECTION
    }
}
