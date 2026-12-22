package io.github.lordofpolls.shellwave.core.billing

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * `foss` flavour: there is no donation here, because there is no non-free billing library here.
 * F-Droid rejects an APK that links Play Billing, so this flavour is the one it builds, and it
 * must not so much as name `com.android.billingclient`.
 *
 * [SupporterState.Unavailable] is not a failure state - Settings treats it as "the Support
 * section does not exist", which is exactly right for a build that cannot take a payment.
 */
class FossSupporterBilling : SupporterBilling {
    override val state: StateFlow<SupporterState> =
        MutableStateFlow<SupporterState>(SupporterState.Unavailable).asStateFlow()

    override fun launchPurchase(activity: Activity, purchaseOptionId: String) = Unit
}

/** Flavour factory used by the manual DI graph in :app (T012, replaces the old Hilt @Binds). */
fun createSupporterBilling(): SupporterBilling = FossSupporterBilling()
