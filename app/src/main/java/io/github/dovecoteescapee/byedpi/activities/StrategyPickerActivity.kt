package io.github.dovecoteescapee.byedpi.activities

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.core.StrategyProfiles
import io.github.dovecoteescapee.byedpi.utility.getPreferences

class StrategyPickerActivity : AppCompatActivity() {
    private val cards = linkedMapOf<StrategyProfiles.Profile, MaterialCardView>()
    private var selected = StrategyProfiles.Profile.Balanced
    private val ease = PathInterpolator(0.16f, 1f, 0.3f, 1f)

    /** Picker order: Auto, then the new multi-stage profiles, then the older single-method ones. */
    private val order = listOf(StrategyProfiles.Profile.Auto) +
        StrategyProfiles.Profile.entries.filter { it.fresh } +
        StrategyProfiles.Profile.entries.filter { it != StrategyProfiles.Profile.Auto && !it.fresh }

    private val ids = mapOf(
        StrategyProfiles.Profile.Auto to R.id.strategy_auto_card,
        StrategyProfiles.Profile.Layered to R.id.strategy_layered_card,
        StrategyProfiles.Profile.FakeMix to R.id.strategy_fakemix_card,
        StrategyProfiles.Profile.Oob to R.id.strategy_oob_card,
        StrategyProfiles.Profile.Balanced to R.id.strategy_balanced_card,
        StrategyProfiles.Profile.Split to R.id.strategy_split_card,
        StrategyProfiles.Profile.Tls to R.id.strategy_tls_card,
        StrategyProfiles.Profile.Messaging to R.id.strategy_messaging_card,
        StrategyProfiles.Profile.Games to R.id.strategy_games_card,
        StrategyProfiles.Profile.Strong to R.id.strategy_strong_card,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_strategy_picker)
        val accent = ZapretAccent.current(this)
        val accentColor = accent.color(this)

        findViewById<View>(R.id.strategy_back).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        val list = findViewById<LinearLayout>(R.id.strategy_list)
        order.forEachIndexed { index, profile ->
            val card = layoutInflater.inflate(R.layout.item_strategy, list, false) as MaterialCardView
            card.id = ids.getValue(profile)
            card.findViewById<TextView>(R.id.strategy_title).setText(profile.title)
            card.findViewById<TextView>(R.id.strategy_description).setText(profile.description)
            card.findViewById<TextView>(R.id.strategy_new).apply {
                visibility = if (profile.fresh) View.VISIBLE else View.GONE
                setTextColor(accentColor)
            }
            card.findViewById<ImageView>(R.id.strategy_check).imageTintList =
                ColorStateList.valueOf(accentColor)
            card.contentDescription = getString(profile.title) + ". " + getString(profile.description)
            card.setOnClickListener { select(profile, animated = true) }
            list.addView(card)
            cards[profile] = card

            if (savedInstanceState == null && animationsEnabled()) {
                card.alpha = 0f
                card.translationY = 14f * resources.displayMetrics.density
                card.animate().alpha(1f).translationY(0f)
                    .setStartDelay(40L + index * 35L).setDuration(420L)
                    .setInterpolator(ease).start()
            }
        }

        val restored = savedInstanceState?.getString("selected_profile")
        select(StrategyProfiles.Profile.entries.firstOrNull { it.id == restored }
            ?: StrategyProfiles.selected(getPreferences()), animated = false)

        findViewById<MaterialButton>(R.id.strategy_apply_button).apply {
            backgroundTintList = ColorStateList.valueOf(accentColor)
            setTextColor(accent.onColor(this@StrategyPickerActivity))
            setOnClickListener {
                StrategyProfiles.apply(getPreferences(), selected)
                setResult(RESULT_OK)
                finish()
            }
        }
    }

    private fun select(profile: StrategyProfiles.Profile, animated: Boolean) {
        selected = profile
        val accentColor = ZapretAccent.current(this).color(this)
        val line = ContextCompat.getColor(this, R.color.zapret_line)
        val density = resources.displayMetrics.density
        cards.forEach { (candidate, card) ->
            val checked = candidate == profile
            card.isChecked = checked
            card.strokeColor = if (checked) accentColor else line
            card.strokeWidth = ((if (checked) 1.8f else 1f) * density).toInt()
            ViewCompat.setStateDescription(card,
                getString(if (checked) R.string.strategy_selected else R.string.strategy_not_selected))
            val check = card.findViewById<ImageView>(R.id.strategy_check)
            val alpha = if (checked) 1f else 0f
            val scale = if (checked) 1f else 0.6f
            if (animated && animationsEnabled()) {
                check.animate().alpha(alpha).scaleX(scale).scaleY(scale)
                    .setDuration(280L).setInterpolator(ease).start()
            } else {
                check.alpha = alpha
                check.scaleX = scale
                check.scaleY = scale
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selected_profile", selected.id)
        super.onSaveInstanceState(outState)
    }

    private fun animationsEnabled(): Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
            android.animation.ValueAnimator.areAnimatorsEnabled()
}
