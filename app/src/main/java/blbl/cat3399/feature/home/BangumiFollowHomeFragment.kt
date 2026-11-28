package blbl.cat3399.feature.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import blbl.cat3399.R
import blbl.cat3399.core.net.BiliClient
import blbl.cat3399.core.ui.TabContentFocusTarget
import blbl.cat3399.databinding.FragmentMyContainerBinding
import blbl.cat3399.feature.custom.CustomMyPageHostFragment
import blbl.cat3399.feature.my.MyLoginFragment
import blbl.cat3399.ui.BackPressHandler
import blbl.cat3399.ui.RefreshKeyHandler

/**
 * 首页「追番」页：未登录时给出扫码登录入口，已登录时承载「我的 → 追番」列表。
 *
 * 复用 [CustomMyPageHostFragment]（它自带 MyNavigator/BackPressHandler），
 * 因此番剧详情跳转、返回键行为与「我的」页完全一致。
 */
class BangumiFollowHomeFragment :
    Fragment(),
    BackPressHandler,
    RefreshKeyHandler,
    TabContentFocusTarget {
    private var _binding: FragmentMyContainerBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        FragmentMyContainerBinding.inflate(inflater, container, false)
            .also { _binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (savedInstanceState == null) showRoot()
    }

    override fun onResume() {
        super.onResume()
        if (childFragmentManager.backStackEntryCount == 0) showRoot()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    override fun handleBackPressed(): Boolean {
        if (childFragmentManager.popBackStackImmediate()) return true
        return (currentChild() as? BackPressHandler)?.handleBackPressed() == true
    }

    override fun handleRefreshKey(): Boolean = (currentChild() as? RefreshKeyHandler)?.handleRefreshKey() == true

    override fun requestFocusPrimaryItemFromTab(): Boolean = requestChildPrimaryFocus { it.requestFocusPrimaryItemFromTab() }

    override fun requestFocusPrimaryItemFromContentSwitch(): Boolean =
        requestChildPrimaryFocus { it.requestFocusPrimaryItemFromContentSwitch() }

    override fun requestFocusPrimaryItemFromBackToTab0(): Boolean =
        requestChildPrimaryFocus { it.requestFocusPrimaryItemFromBackToTab0() }

    private fun requestChildPrimaryFocus(block: (TabContentFocusTarget) -> Boolean): Boolean {
        val child = currentChild()
        val target = child as? TabContentFocusTarget
        if (target != null && block(target)) return true
        val childView = child?.view ?: return false
        return childView.findViewById<View?>(R.id.btn_login)?.requestFocus() == true || childView.requestFocus()
    }

    private fun currentChild(): Fragment? = childFragmentManager.findFragmentById(R.id.my_container)

    private fun showRoot() {
        if (_binding == null || childFragmentManager.isStateSaved) return
        val wantLogin = !BiliClient.cookies.hasSessData()
        val current = currentChild()
        if (wantLogin && current is MyLoginFragment) return
        if (!wantLogin && current is CustomMyPageHostFragment) return
        val target = if (wantLogin) MyLoginFragment() else CustomMyPageHostFragment.newBangumi()
        childFragmentManager
            .beginTransaction()
            .setReorderingAllowed(true)
            .replace(R.id.my_container, target)
            .commit()
    }
}
