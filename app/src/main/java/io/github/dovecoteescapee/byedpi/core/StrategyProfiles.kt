package io.github.dovecoteescapee.byedpi.core

import android.content.Context
import android.content.SharedPreferences
import io.github.dovecoteescapee.byedpi.R

object StrategyProfiles {
    const val KEY = "byedpi_strategy_profile"
    const val ACTIVE_KEY = "byedpi_strategy_active_profile"
    /** Multi-stage command line of the active built-in profile; absent for single-method profiles. */
    const val ARGS_KEY = "byedpi_profile_args"
    private const val CONFIG_VERSION_KEY = "byedpi_strategy_config_version"
    // Bump only when an existing profile changes: migration rewrites hand-tuned values.
    private const val CONFIG_VERSION = 1
    private const val DEFAULT_ID = "balanced"

    private val configurationKeys = setOf(
        KEY, ACTIVE_KEY, CONFIG_VERSION_KEY, ARGS_KEY,
        "byedpi_enable_cmd_settings", "byedpi_desync_method", "byedpi_split_position",
        "byedpi_split_at_host", "byedpi_tlsrec_enabled", "byedpi_tlsrec_position",
        "byedpi_tlsrec_at_sni", "byedpi_fake_ttl", "byedpi_fake_offset",
        "byedpi_desync_http", "byedpi_desync_https", "byedpi_desync_udp", "byedpi_udp_fake_count",
        "messaging_compat", "telegram_compat")

    /** Keys of the single-method editor. Changing one of them drops a multi-stage profile. */
    val manualTuningKeys = setOf(
        "byedpi_desync_method", "byedpi_split_position", "byedpi_split_at_host",
        "byedpi_tlsrec_enabled", "byedpi_tlsrec_position", "byedpi_tlsrec_at_sni",
        "byedpi_fake_ttl", "byedpi_fake_offset", "byedpi_desync_http", "byedpi_desync_https",
        "byedpi_desync_udp", "byedpi_udp_fake_count", "byedpi_fake_sni", "byedpi_oob_data",
        "byedpi_host_mixed_case", "byedpi_domain_mixed_case", "byedpi_host_remove_spaces",
        "byedpi_drop_sack")

    fun snapshot(preferences: SharedPreferences): Map<String, Any?> =
        preferences.all.filterKeys { it in configurationKeys }

    fun restore(preferences: SharedPreferences, snapshot: Map<String, Any?>) {
        val editor = preferences.edit()
        configurationKeys.forEach { key ->
            when (val value = snapshot[key]) {
                null -> editor.remove(key)
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                else -> error("Unexpected preset preference type")
            }
        }
        editor.apply()
    }

    /*
     * Multi-stage strategies. ByeDPI tries the groups in order: -A starts a new
     * group that is used when the previous one hits the listed failure
     * (t = reset/timeout, s = TLS error, n = always). They follow the strategies
     * alternative multi-stage configurations; the probe must test each network.
     */
    private const val CHAIN = "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s"
    private const val LAYERED_ARGS =
        "-Ku -a3 -An -Kt,h $CHAIN -t15 -b4500 -r1+s -S -Mh,d " +
            "-As -Kt,h $CHAIN -t15 -b4500 -S -Mh,d -An"
    private const val FAKE_MIX_ARGS =
        "-s1 -q1 -a1 -Y -At -a1 -S -f-1 -r1+s -a1 -As -d1+s -O1 -s29+s -a1"
    private const val OOB_ARGS = "-q1+s -s25+s -o5+s -As"

    enum class Profile(
        val id: String,
        val title: Int,
        val description: Int,
        val method: String = "disorder",
        val splitPosition: Int = 1,
        val splitAtHost: Boolean = false,
        val tlsRecordSplit: Boolean = false,
        val tlsRecordSplitAtSni: Boolean = false,
        val fakeTtl: Int = 8,
        val fakeOffset: Int = 0,
        val desyncUdp: Boolean = false,
        val udpFakeCount: Int = 0,
        /** ByeDPI command line; when set it replaces the single-method fields. */
        val args: String? = null,
        /** Newer multi-stage profiles are marked in the picker. */
        val fresh: Boolean = false,
    ) {
        Auto("auto", R.string.strategy_auto, R.string.strategy_auto_description,
            tlsRecordSplit = true, tlsRecordSplitAtSni = true),
        Layered("layered", R.string.strategy_layered, R.string.strategy_layered_description,
            desyncUdp = true, udpFakeCount = 3, args = LAYERED_ARGS, fresh = true),
        FakeMix("fakemix", R.string.strategy_fakemix, R.string.strategy_fakemix_description,
            desyncUdp = true, udpFakeCount = 1, args = FAKE_MIX_ARGS, fresh = true),
        Oob("oob", R.string.strategy_oob, R.string.strategy_oob_description,
            args = OOB_ARGS, fresh = true),
        Balanced("balanced", R.string.strategy_balanced, R.string.strategy_balanced_description,
            desyncUdp = true, udpFakeCount = 1),
        Split("split", R.string.strategy_split, R.string.strategy_split_description,
            method = "split"),
        Tls("tls", R.string.strategy_tls, R.string.strategy_tls_description,
            method = "split", splitAtHost = true, tlsRecordSplit = true, tlsRecordSplitAtSni = true),
        Messaging("messaging", R.string.strategy_messaging, R.string.strategy_messaging_description,
            tlsRecordSplit = true, tlsRecordSplitAtSni = true, desyncUdp = true, udpFakeCount = 1),
        Games("games", R.string.strategy_games, R.string.strategy_games_description,
            desyncUdp = true, udpFakeCount = 2),
        Strong("strong", R.string.strategy_strong, R.string.strategy_strong_description,
            method = "fake", splitPosition = -1, tlsRecordSplit = true, tlsRecordSplitAtSni = true,
            desyncUdp = true, udpFakeCount = 1);

        val mediaReady: Boolean
            get() = desyncUdp && udpFakeCount > 0
    }

    /**
     * Order used by the automatic picker after the previously working profile:
     * multi-stage profiles first, then the single-method ones that still help
     * on lighter DPI.
     */
    val probeOrder = listOf(
        Profile.Layered, Profile.FakeMix, Profile.Oob, Profile.Tls,
        Profile.Split, Profile.Strong, Profile.Balanced,
    )

    fun selected(preferences: SharedPreferences): Profile =
        Profile.entries.firstOrNull {
            it.id == preferences.getString(KEY, DEFAULT_ID)
        } ?: Profile.Balanced

    fun active(preferences: SharedPreferences): Profile {
        val selected = selected(preferences)
        if (selected != Profile.Auto) return selected
        return Profile.entries.firstOrNull {
            it != Profile.Auto && it.id == preferences.getString(ACTIVE_KEY, DEFAULT_ID)
        } ?: Profile.Balanced
    }

    fun apply(preferences: SharedPreferences, profile: Profile) {
        val active = if (profile == Profile.Auto) active(preferences) else profile
        writeConfiguration(preferences, selected = profile, active = active)
    }

    /** Rewrites old presets once so upgrades receive the current settings. */
    fun migrateIfNeeded(preferences: SharedPreferences) {
        if (preferences.getInt(CONFIG_VERSION_KEY, 0) >= CONFIG_VERSION) return
        if (preferences.getBoolean("byedpi_enable_cmd_settings", false)) {
            preferences.edit().putInt(CONFIG_VERSION_KEY, CONFIG_VERSION).apply()
            return
        }

        val selected = selected(preferences)
        val active = if (selected == Profile.Auto) active(preferences) else selected
        writeConfiguration(preferences, selected, active)
    }

    fun applyAutoCandidate(preferences: SharedPreferences, profile: Profile) {
        require(profile != Profile.Auto) { "Auto cannot be used as its own candidate" }
        writeConfiguration(preferences, selected = Profile.Auto, active = profile)
    }

    fun stageAutoCandidate(preferences: SharedPreferences, profile: Profile) {
        require(profile != Profile.Auto) { "Auto cannot be used as its own candidate" }
        writeActiveConfiguration(preferences.edit(), profile).apply()
    }

    /** Builds an isolated single-method probe configuration without publishing a profile. */
    fun candidatePreferences(
        base: ByeDpiProxyUIPreferences,
        profile: Profile,
    ): ByeDpiProxyUIPreferences {
        require(profile != Profile.Auto) { "Auto cannot be used as its own candidate" }
        return ByeDpiProxyUIPreferences(
            ip = base.ip,
            port = base.port,
            maxConnections = base.maxConnections,
            bufferSize = base.bufferSize,
            defaultTtl = base.defaultTtl.takeIf { base.customTtl },
            noDomain = base.noDomain,
            desyncHttp = true,
            desyncHttps = true,
            desyncUdp = profile.desyncUdp,
            desyncMethod = ByeDpiProxyUIPreferences.DesyncMethod.fromName(profile.method),
            splitPosition = profile.splitPosition,
            splitAtHost = profile.splitAtHost,
            fakeTtl = profile.fakeTtl,
            fakeSni = base.fakeSni,
            oobChar = (base.oobChar.toInt() and 0xff).toChar().toString(),
            hostMixedCase = base.hostMixedCase,
            domainMixedCase = base.domainMixedCase,
            hostRemoveSpaces = base.hostRemoveSpaces,
            tlsRecordSplit = profile.tlsRecordSplit,
            tlsRecordSplitPosition = 1,
            tlsRecordSplitAtSni = profile.tlsRecordSplitAtSni,
            hostsMode = base.hostsMode,
            hosts = base.hosts,
            tcpFastOpen = base.tcpFastOpen,
            udpFakeCount = profile.udpFakeCount,
            dropSack = base.dropSack,
            byedpiFakeOffset = profile.fakeOffset,
        )
    }

    /** Probe configuration for any profile; multi-stage ones keep the listen address of [base]. */
    fun probePreferences(base: ByeDpiProxyUIPreferences, profile: Profile): ByeDpiProxyPreferences =
        profile.args?.let { ByeDpiProxyCmdPreferences.forProfile(base, it) }
            ?: candidatePreferences(base, profile)

    private fun writeConfiguration(
        preferences: SharedPreferences,
        selected: Profile,
        active: Profile,
    ) {
        val editor = preferences.edit()
            .putString(KEY, selected.id)
            .putString(ACTIVE_KEY, active.id)
            .putInt(CONFIG_VERSION_KEY, CONFIG_VERSION)
        writeActiveConfiguration(editor, active).apply()
    }

    private fun writeActiveConfiguration(
        editor: SharedPreferences.Editor,
        active: Profile,
    ): SharedPreferences.Editor {
        editor
            .putBoolean("byedpi_enable_cmd_settings", false)
            .putString("byedpi_desync_method", active.method)
            .putString("byedpi_split_position", active.splitPosition.toString())
            .putBoolean("byedpi_split_at_host", active.splitAtHost)
            .putBoolean("byedpi_tlsrec_enabled", active.tlsRecordSplit)
            .putString("byedpi_tlsrec_position", "1")
            .putBoolean("byedpi_tlsrec_at_sni", active.tlsRecordSplitAtSni)
            .putString("byedpi_fake_ttl", active.fakeTtl.toString())
            .putString("byedpi_fake_offset", active.fakeOffset.toString())
            .putBoolean("byedpi_desync_http", true)
            .putBoolean("byedpi_desync_https", true)
            .putBoolean("byedpi_desync_udp", active.desyncUdp)
            .putString("byedpi_udp_fake_count", active.udpFakeCount.toString())
            .remove("messaging_compat")
            .remove("telegram_compat")
        if (active.args != null) editor.putString(ARGS_KEY, active.args) else editor.remove(ARGS_KEY)
        return editor
    }

    fun title(context: Context, preferences: SharedPreferences): String {
        val selected = selected(preferences)
        return if (selected == Profile.Auto) {
            context.getString(
                R.string.strategy_auto_active,
                context.getString(active(preferences).title),
            )
        } else {
            context.getString(selected.title)
        }
    }

    fun diagnosticLabel(preferences: SharedPreferences): String {
        val selected = selected(preferences)
        return if (selected == Profile.Auto) {
            "auto · active=${active(preferences).id}"
        } else {
            selected.id
        }
    }
}
