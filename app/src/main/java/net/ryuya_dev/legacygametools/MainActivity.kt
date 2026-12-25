package net.ryuya_dev.legacygametools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager.NameNotFoundException
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.CompoundButton.OnCheckedChangeListener
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import com.google.android.material.R as MaterialR
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textview.MaterialTextView

/** 対応ゲームごとにインストール済みのバージョン、設定スイッチ、起動ボタンを表示する。 */
class MainActivity : AppCompatActivity() {
    private class GameViews(
        val status: MaterialTextView,
        val version: MaterialTextView,
        val missing: MaterialTextView,
        val open: MaterialButton,
    )

    private val gameViews = mutableMapOf<String, GameViews>()
    private lateinit var preferences: SharedPreferences
    private val statusListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.endsWith(".status")) refreshStatuses()
    }

    public override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        preferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false)
        val root = column()
        root.setBackgroundColor(MaterialColors.getColor(root, MaterialR.attr.colorSurface))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(
            root,
            OnApplyWindowInsetsListener { view: View, insets: WindowInsetsCompat ->
                val bars = insets.getInsets(Type.systemBars() or Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            },
        )
        val toolbar = MaterialToolbar(this)
        toolbar.setTitle(R.string.app_name)
        root.addView(toolbar, LayoutParams(-1, -2))
        val scroll = ScrollView(this)
        root.addView(scroll, LayoutParams(-1, 0, 1f))
        val page = column()
        page.setPadding(dp(20f), dp(12f), dp(20f), dp(24f))
        val contentWidth = if (resources.configuration.screenWidthDp >= 680) dp(640f) else -1
        scroll.addView(page, FrameLayout.LayoutParams(contentWidth, -2, Gravity.CENTER_HORIZONTAL))
        page.addView(
            styled(
                text(getString(R.string.heading), true),
                MaterialR.style.TextAppearance_Material3_HeadlineSmall,
                MaterialR.attr.colorOnSurface,
            ),
        )
        page.addView(text(getString(R.string.setup), false))
        for (game in Games.PACKAGES) addGame(page, game)
        card(page).addView(materialYouSetting(), -1, -2)
        val about = column()
        page.addView(about, LayoutParams(-1, -2).apply { topMargin = dp(20f) })
        about.addView(styled(text(getString(R.string.about), true),
            MaterialR.style.TextAppearance_Material3_TitleMedium, androidx.appcompat.R.attr.colorPrimary))
        about.addView(text(getString(R.string.scope_note), false))
        val source = button(getString(R.string.source))
        source.setOnClickListener { view ->
            try {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/OneUI-Mods/legacy-game-tools"),
                    ),
                )
            } catch (_: ActivityNotFoundException) {
                Snackbar.make(view, R.string.no_browser_found, Snackbar.LENGTH_LONG).show()
            }
        }
        about.addView(source, buttonSize())
        val licenses = button(getString(R.string.licenses))
        licenses.setOnClickListener(
            android.view.View.OnClickListener { startActivity(Intent(this, LicensesActivity::class.java)) },
        )
        about.addView(licenses, buttonSize())
    }

    private fun addGame(page: LinearLayout, game: String) {
        val card = card(page)
        val label: String? = if (Games.D4U == game) "グルミク D4U" else "セカイ"
        card.addView(
            styled(
                text(label, true),
                MaterialR.style.TextAppearance_Material3_TitleLarge,
                MaterialR.attr.colorOnSurface,
            ),
        )
        val version = text("", false)
        version.setTextAppearance(MaterialR.style.TextAppearance_Material3_LabelLarge)
        card.addView(version)
        val status =
            styled(
                text("", false),
                MaterialR.style.TextAppearance_Material3_BodyMedium,
                MaterialR.attr.colorOnSurface,
            )
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE)
        status.setPadding(0, dp(2f), 0, dp(6f))
        card.addView(status)
        val toggle = MaterialSwitch(this)
        toggle.setText(R.string.compatibility)
        toggle.setMinHeight(dp(56f))
        toggle.setChecked(preferences.getBoolean(game, true))
        toggle.setOnCheckedChangeListener(
            OnCheckedChangeListener { button: CompoundButton?, checked: Boolean ->
                preferences.edit().putBoolean(game, checked).apply()
            },
        )
        card.addView(toggle)
        val missing = text(getString(R.string.not_installed_preconfigure), false)
        card.addView(missing)
        if (Games.SEKAI == game) {
            val life = MaterialSwitch(this)
            life.setText(R.string.prevent_life_loss)
            life.setMinHeight(dp(56f))
            life.setChecked(preferences.getBoolean("sekai.prevent_life_loss", true))
            life.setEnabled(toggle.isChecked())
            life.setOnCheckedChangeListener(
                OnCheckedChangeListener { button: CompoundButton?, checked: Boolean ->
                    preferences.edit().putBoolean("sekai.prevent_life_loss", checked).apply()
                },
            )
            toggle.setOnCheckedChangeListener(
                OnCheckedChangeListener { button: CompoundButton?, checked: Boolean ->
                    preferences.edit().putBoolean(game, checked).apply()
                    life.setEnabled(checked)
                    card.findViewWithTag<View?>("title_tap")?.setEnabled(checked)
                    card.findViewWithTag<View?>("fast_transition")?.setEnabled(checked)
                },
            )
            card.addView(life)
            card.addView(text(getString(R.string.prevent_life_loss_note), false))
            addSekaiOption(card, "title_tap", R.string.title_tap, toggle.isChecked())
            addSekaiOption(card, "fast_transition", R.string.fast_transition, toggle.isChecked())
            card.addView(text(getString(R.string.fast_transition_note), false))
        }
        card.addView(text(getString(R.string.restart_note), false))
        val open = button(getString(R.string.open_game))
        gameViews[game] = GameViews(status, version, missing, open)
        open.setOnClickListener { view ->
            val launch = packageManager.getLaunchIntentForPackage(game)
            if (launch == null) {
                Snackbar.make(view, R.string.not_installed, Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                startActivity(launch)
            } catch (_: ActivityNotFoundException) {
                Snackbar.make(view, R.string.not_installed, Snackbar.LENGTH_SHORT).show()
            }
        }
        card.addView(open, buttonSize())
        val resetGuard = outlinedButton(getString(R.string.crash_guard_reset))
        resetGuard.setOnClickListener { view: View ->
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.crash_guard_reset)
                .setMessage(getString(R.string.crash_guard_reset_confirm, label))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.crash_guard_reset_action) { _, _ ->
                    val key = "$game.${ConfigProvider.GUARD_RESET_EPOCH}"
                    val nextEpoch = maxOf(System.currentTimeMillis(), preferences.getLong(key, 0L) + 1L)
                    preferences.edit()
                        .putLong(key, nextEpoch)
                        .putString("$game.status", "not_run")
                        .apply()
                    refreshStatuses()
                    Snackbar.make(view, R.string.crash_guard_reset_done, Snackbar.LENGTH_LONG).show()
                }
                .show()
        }
        card.addView(resetGuard, buttonSize())
    }

    private fun addSekaiOption(card: LinearLayout, key: String?, label: Int, enabled: Boolean) {
        val option = MaterialSwitch(this)
        option.setTag(key)
        option.setText(label)
        option.setMinHeight(dp(56f))
        option.setEnabled(enabled)
        option.setChecked(preferences.getBoolean("sekai." + key, true))
        option.setOnCheckedChangeListener(
            OnCheckedChangeListener { button: CompoundButton?, checked: Boolean ->
                preferences.edit().putBoolean("sekai." + key, checked).apply()
            },
        )
        card.addView(option)
    }

    override fun onStart() {
        super.onStart()
        preferences.registerOnSharedPreferenceChangeListener(statusListener)
    }

    override fun onStop() {
        preferences.unregisterOnSharedPreferenceChangeListener(statusListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        gameViews.forEach { (game, views) ->
            val info = try {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(game, 0)
            } catch (_: NameNotFoundException) {
                null
            }
            val installed = info != null
            views.version.text = info?.let { it.versionName ?: it.longVersionCode.toString() }
                ?: getString(R.string.not_installed)
            val ink = if (installed) androidx.appcompat.R.attr.colorPrimary else MaterialR.attr.colorOnSurfaceVariant
            views.version.setTextColor(MaterialColors.getColor(views.version, ink))
            views.missing.visibility = if (installed) View.GONE else View.VISIBLE
            views.open.isEnabled = installed
        }
        refreshStatuses()
    }

    private fun refreshStatuses() {
        gameViews.forEach { (game, views) ->
            val status = preferences.getString(game + ".status", "not_run")
            val label: Int =
                when (status) {
                    "active" -> R.string.active
                    "disabled" -> R.string.disabled
                    "crash_guard" -> R.string.crash_guard_blocked
                    "unsupported_engine",
                    "signature_mismatch" -> R.string.unsupported
                    "ready",
                    "waiting" -> R.string.waiting
                    "load_failed",
                    "hook_failed" -> R.string.failed
                    else -> R.string.not_run
                }
            views.status.setText(
                if ("not_run" == status) getString(label)
                else getString(R.string.last_status, getString(label)),
            )
        }
    }

    private fun card(page: LinearLayout): LinearLayout {
        val card = MaterialCardView(this)
        card.setRadius(dp(24f).toFloat())
        card.strokeWidth = 0
        card.cardElevation = 0f
        card.setCardBackgroundColor(MaterialColors.getColor(card, MaterialR.attr.colorSurfaceContainerLow))
        val layout = LayoutParams(-1, -2)
        layout.topMargin = dp(16f)
        page.addView(card, layout)
        val content = column()
        content.setPadding(dp(20f), dp(16f), dp(20f), dp(16f))
        card.addView(content)
        return content
    }

    private fun column(): LinearLayout {
        val result = LinearLayout(this)
        result.setOrientation(LinearLayout.VERTICAL)
        return result
    }

    private fun text(value: String?, title: Boolean): MaterialTextView {
        val result = MaterialTextView(this)
        result.setText(value)
        result.setTextAppearance(
            if (title) MaterialR.style.TextAppearance_Material3_TitleMedium
            else MaterialR.style.TextAppearance_Material3_BodyMedium,
        )
        result.setTextColor(
            MaterialColors.getColor(
                result,
                if (title) MaterialR.attr.colorOnSurface else MaterialR.attr.colorOnSurfaceVariant,
            ),
        )
        if (title) ViewCompat.setAccessibilityHeading(result, true)
        result.setLineSpacing(dp(2f).toFloat(), 1f)
        result.setPadding(0, dp(2f), 0, dp(6f))
        return result
    }

    private fun styled(view: MaterialTextView, style: Int, color: Int): MaterialTextView {
        view.setTextAppearance(style)
        view.setTextColor(MaterialColors.getColor(view, color))
        return view
    }

    private fun button(title: String?): MaterialButton {
        val result = MaterialButton(this)
        result.setText(title)
        result.setMinHeight(dp(48f))
        result.setMinimumHeight(dp(48f))
        return result
    }

    private fun outlinedButton(title: String?): MaterialButton {
        val result = MaterialButton(this, null, MaterialR.attr.materialButtonOutlinedStyle)
        result.setText(title)
        result.setMinHeight(dp(48f))
        result.setMinimumHeight(dp(48f))
        return result
    }

    private fun buttonSize(): LayoutParams {
        val size = LayoutParams(-1, -2)
        size.topMargin = dp(8f)
        return size
    }

    private fun dp(value: Float): Int {
        return Math.round(value * getResources().getDisplayMetrics().density)
    }
}
