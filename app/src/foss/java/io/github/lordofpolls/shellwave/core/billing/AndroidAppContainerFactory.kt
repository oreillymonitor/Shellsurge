package io.github.lordofpolls.shellwave.di

import android.content.Context
import io.github.lordofpolls.shellwave.core.billing.createSupporterBilling

/**
 * Flavour-side construction of the Android DI graph (T012): the only difference
 * between flavours is which SupporterBilling implementation is bound.
 */
fun createAndroidAppContainer(context: Context): AndroidAppContainer =
    AndroidAppContainer(context, supporterBillingProvider = ::createSupporterBilling)
