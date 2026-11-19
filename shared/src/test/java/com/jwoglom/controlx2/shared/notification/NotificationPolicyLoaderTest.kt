package com.jwoglom.controlx2.shared.notification

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 通知策略四格骨架的回归测试。
 *
 * 单测工作目录是 `shared/`；真实资产在 `shared/src/main/assets/`，所以直接读 `src/...`。
 * 这比对着一份内联 JSON 断言更接近线上路径：JSON 改坏了这里会红。
 */
class NotificationPolicyLoaderTest {

    private fun asset(path: String): File {
        val file = File("src/main/assets/$path")
        assertTrue("assets policy missing: ${file.absolutePath}", file.exists())
        return file
    }

    private fun loadAsset(
        platform: NotificationPlatform,
        model: NotificationPumpModel,
    ): NotificationPolicy {
        val base = asset(NotificationPolicyLoader.BASE_ASSET).readText()
        val overlay = asset(NotificationPolicyLoader.overlayAssetName(platform, model)).readText()
        return NotificationPolicyLoader.parse(
            NotificationPolicyLoader.compose(base, listOf(overlay)),
            platform,
            model,
            loadedAtMillis = 0L,
        )
    }

    @Test
    fun assetMatrixHasBaseAndFourSlots() {
        listOf(
            "notification-policy/base.json",
            "notification-policy/mobile/slimx2.json",
            "notification-policy/mobile/mobi.json",
            "notification-policy/wear/slimx2.json",
            "notification-policy/wear/mobi.json",
        ).forEach { asset(it) }
    }

    @Test
    fun allFourCellsParseWithoutRejection() {
        for (platform in NotificationPlatform.values()) {
            for (model in NotificationPumpModel.values()) {
                val policy = loadAsset(platform, model)
                assertEquals(platform, policy.platform)
                assertEquals(model, policy.model)
                assertEquals(NotificationPolicySource.ASSET, policy.source)
                assertTrue(
                    "${platform.key}/${model.key} rejected: ${policy.diagnostics.rejected}",
                    policy.diagnostics.rejected.isEmpty(),
                )
                assertTrue(
                    "${platform.key}/${model.key} typeMismatch: ${policy.diagnostics.typeMismatch}",
                    policy.diagnostics.typeMismatch.isEmpty(),
                )
                assertTrue(
                    "${platform.key}/${model.key} unknown: ${policy.diagnostics.unknownKeys}",
                    policy.diagnostics.unknownKeys.isEmpty(),
                )
                assertEquals(
                    NotificationRegistry.DEFAULT_ENTRIES.size,
                    policy.entries.size,
                )
            }
        }
    }

    @Test
    fun connectionAlertStaysOffUntilWeChooseToAddIt() {
        val policy = loadAsset(NotificationPlatform.MOBILE, NotificationPumpModel.SLIMX2)
        assertFalse(policy.spec(NotificationRegistry.KEY_CONNECTION_ALERT).enabled)
    }

    @Test
    fun bolusUnknownLatchesUntilResolvedByDefault() {
        val policy = loadAsset(NotificationPlatform.MOBILE, NotificationPumpModel.SLIMX2)
        assertTrue(policy.spec(NotificationRegistry.KEY_BOLUS_UNKNOWN).latchUntilResolved)
    }

    @Test
    fun overlayAssetNameIsPlatformAndModel() {        assertEquals(
            "notification-policy/mobile/slimx2.json",
            NotificationPolicyLoader.overlayAssetName(
                NotificationPlatform.MOBILE,
                NotificationPumpModel.SLIMX2,
            ),
        )
        assertEquals(
            "notification-policy/mobile/mobi.json",
            NotificationPolicyLoader.overlayAssetName(
                NotificationPlatform.MOBILE,
                NotificationPumpModel.MOBI,
            ),
        )
        assertEquals(
            "notification-policy/wear/slimx2.json",
            NotificationPolicyLoader.overlayAssetName(
                NotificationPlatform.WEAR,
                NotificationPumpModel.SLIMX2,
            ),
        )
        assertEquals(
            "notification-policy/wear/mobi.json",
            NotificationPolicyLoader.overlayAssetName(
                NotificationPlatform.WEAR,
                NotificationPumpModel.MOBI,
            ),
        )
    }

    @Test
    fun overlayOnlyOverridesWrittenField() {
        val base = """
            {"schemaVersion":1,
             "entries":{
               "bolus.progress":{"family":"PROGRESS","level":"L1","enabled":true,"terminalTtlMs":600000,
                 "actions":["OPEN_APP","CANCEL_BOLUS"]}}}
        """.trimIndent()
        val overlay = """
            {"entries":{"bolus.progress":{"terminalTtlMs":120000}}}
        """.trimIndent()

        val policy = NotificationPolicyLoader.parse(
            NotificationPolicyLoader.compose(base, listOf(overlay)),
            NotificationPlatform.MOBILE,
            NotificationPumpModel.SLIMX2,
            0L,
        )
        val spec = policy.spec(NotificationRegistry.KEY_BOLUS_PROGRESS)

        assertEquals(120_000L, spec.terminalTtlMs)
        assertEquals(NotificationFamily.PROGRESS, spec.family)
        assertEquals(NotificationLevel.L1, spec.level)
        assertTrue(spec.enabled)
        assertEquals(
            setOf(NotificationAction.OPEN_APP, NotificationAction.CANCEL_BOLUS),
            spec.actions,
        )
    }

    @Test
    fun clinicalCriticalCannotBeDisabledOrDowngraded() {
        val json = """
            {"schemaVersion":1,
             "entries":{
               "bolus.failure":{"family":"GENERAL","level":"L4","severity":"INFO",
                 "enabled":false,"interrupt":"NONE","terminalTtlMs":600000}}}
        """.trimIndent()

        val policy = NotificationPolicyLoader.parse(
            json,
            NotificationPlatform.MOBILE,
            NotificationPumpModel.SLIMX2,
            0L,
        )
        val spec = policy.spec(NotificationRegistry.KEY_BOLUS_FAILURE)

        assertEquals(NotificationFamily.CLINICAL, spec.family)
        assertEquals(NotificationSeverity.CRITICAL, spec.severity)
        assertEquals(NotificationLevel.L2, spec.level)
        assertTrue(spec.enabled)
        assertEquals(NotificationInterrupt.ALARM_UNTIL_ACK, spec.interrupt)
        assertEquals(0L, spec.terminalTtlMs)
        assertTrue(
            "expected fail-open diagnostics: ${policy.diagnostics.rejected}",
            policy.diagnostics.rejected.any { it.contains("locked=CLINICAL") },
        )
    }

    @Test
    fun noiseCannotBecomeVisibleNotification() {
        val json = """
            {"schemaVersion":1,
             "entries":{
               "noise.query":{"family":"NOISE","level":"L1","enabled":true,"interrupt":"ALERT_ONCE"}}}
        """.trimIndent()

        val policy = NotificationPolicyLoader.parse(
            json,
            NotificationPlatform.MOBILE,
            NotificationPumpModel.SLIMX2,
            0L,
        )
        val spec = policy.spec(NotificationRegistry.KEY_NOISE_QUERY)

        assertEquals(NotificationLevel.L4, spec.level)
        assertFalse(spec.enabled)
        assertEquals(NotificationInterrupt.NONE, spec.interrupt)
    }

    @Test
    fun unknownEntryKeyIsRejected() {
        val json = """
            {"schemaVersion":1,
             "entries":{"bogus.notification":{"family":"GENERAL","level":"L3"}}}
        """.trimIndent()

        val policy = NotificationPolicyLoader.parse(
            json,
            NotificationPlatform.MOBILE,
            NotificationPumpModel.SLIMX2,
            0L,
        )

        assertTrue(
            "unknown key not diagnosed: ${policy.diagnostics.unknownKeys}",
            policy.diagnostics.unknownKeys.contains("entries.bogus.notification"),
        )
        assertEquals(NotificationRegistry.DEFAULT_ENTRIES.size, policy.entries.size)
    }

    @Test
    fun criticalThresholdCannotBeEarlierThanWarning() {
        val json = """
            {"schemaVersion":1,
             "thresholds":{"warnUnknownMs":300000,"criticalUnknownMs":1000}}
        """.trimIndent()

        val policy = NotificationPolicyLoader.parse(
            json,
            NotificationPlatform.MOBILE,
            NotificationPumpModel.SLIMX2,
            0L,
        )

        assertEquals(300_000L, policy.thresholds.warnUnknownMs)
        assertEquals(300_000L, policy.thresholds.criticalUnknownMs)
        assertTrue(
            "threshold order not diagnosed: ${policy.diagnostics.rejected}",
            policy.diagnostics.rejected.any { it.contains("criticalUnknownMs<warnUnknownMs") },
        )
    }
}
