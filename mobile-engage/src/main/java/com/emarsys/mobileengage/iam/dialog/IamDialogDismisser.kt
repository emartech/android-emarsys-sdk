package com.emarsys.mobileengage.iam.dialog

import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager

object IamDialogDismisser {

    fun dismiss(fragmentManager: FragmentManager) {
        val fragment = fragmentManager.findFragmentByTag(IamDialog.TAG) ?: return
        if (fragmentManager.isStateSaved) {
            fragmentManager.beginTransaction().remove(fragment).commitAllowingStateLoss()
        } else {
            if (fragment is DialogFragment) {
                fragment.dismiss()
            }
            fragmentManager.beginTransaction().remove(fragment).commitNow()
        }
    }
}
