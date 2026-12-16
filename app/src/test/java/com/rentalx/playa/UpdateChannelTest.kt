package com.rentalx.playa

import com.rentalx.playa.data.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A release's version is read from its title, then its tag, then its assets —
 * rolling channel names are not versions (issue #38).
 */
class UpdateChannelTest {
    @Test
    fun `title wins over a channel tag`() {
        assertEquals(
            "v1.9.4",
            AppUpdateChecker.releaseVersion("RX Playa v1.9.4", "beta", listOf("rx-playa-1.9.4-arm64.apk")),
        )
    }

    @Test
    fun `a channel tag falls through to the asset name`() {
        assertEquals(
            "v1.9.4",
            AppUpdateChecker.releaseVersion(null, "stable", listOf("rxplaya-v1.9.4-universal.apk")),
        )
    }

    @Test
    fun `a plain tag is the version`() {
        assertEquals("v2.0.1", AppUpdateChecker.releaseVersion(null, "v2.0.1", emptyList()))
    }

    @Test
    fun `dotted versions compare by component`() {
        assertEquals(1, AppUpdateChecker.compareVersions("v1.10.0", "1.9.4"))
        assertEquals(-1, AppUpdateChecker.compareVersions("v1.9.3", "1.9.4"))
        assertEquals(0, AppUpdateChecker.compareVersions("v1.9.4", "1.9.4"))
        assertEquals(1, AppUpdateChecker.compareVersions("v107", "v106"))
    }

    @Test
    fun `a release nobody labelled has no version`() {
        assertNull(AppUpdateChecker.releaseVersion("Rolling", "latest", listOf("app-universal.apk")))
    }

    @Test
    fun `a newer target is an update and an older one a rollback`() {
        assertEquals(
            AppUpdateChecker.ChannelChange.Update,
            AppUpdateChecker.channelChange("v1.9.3", "v1.9.4"),
        )
        assertEquals(
            AppUpdateChecker.ChannelChange.Rollback,
            AppUpdateChecker.channelChange("v1.9.4", "v1.9.3"),
        )
    }

    @Test
    fun `the channel being switched to does not decide the wording`() {
        // And both moving backwards: in this fork the beta line is numbered
        // 46xx, above the dotted 1.9.x line, so leaving it for stable is a real
        // downgrade and the card has to say so rather than call it an update
        // because the switch points at the stable channel.
        assertEquals(
            AppUpdateChecker.ChannelChange.Rollback,
            AppUpdateChecker.channelChange("v46b1", "v1.9.5"),
        )
        assertEquals(
            AppUpdateChecker.ChannelChange.Rollback,
            AppUpdateChecker.channelChange("v46b1", "v45"),
        )
    }

    @Test
    fun `the version already installed is not a rollback`() {
        // Two spellings of one version: the switch changes the channel, not it.
        assertEquals(
            AppUpdateChecker.ChannelChange.Update,
            AppUpdateChecker.channelChange("v1.9.4", "1.9.4"),
        )
    }

    @Test
    fun `the beta channel takes the newest version, not the first listed`() {
        // GitHub orders by creation date. A backported stable published after a
        // beta would come first while carrying the older number.
        assertEquals("v46b24", AppUpdateChecker.newestOf(listOf("v1.9.5", "v46b24")))
        assertEquals("v1.10.0", AppUpdateChecker.newestOf(listOf("v1.9.5", null, "v1.10.0")))
        assertNull(AppUpdateChecker.newestOf(listOf(null, null)))
        assertNull(AppUpdateChecker.newestOf(emptyList()))
    }

    @Test
    fun `the fork's own beta spelling orders above the line it replaced`() {
        assertEquals(1, AppUpdateChecker.compareVersions("b47v6", "b47v5"))
        assertEquals(1, AppUpdateChecker.compareVersions("b47v6", "v46b24"))
        assertEquals("b47v6", AppUpdateChecker.versionToken("RX Playa 2.0.0 - b47v6 beta"))
    }

    @Test
    fun `a stated versionCode outranks the names`() {
        // This fork's betas are `b47v6`, which reads as `v6` — below the `v46b24`
        // line it replaced — so names alone offered the older 1.9.1 beta to a
        // phone on 2.0.0. The versionCode each release states settles it.
        val candidates = listOf(
            AppUpdateChecker.ReleaseCandidate(version = "v46b24", versionCode = 95),
            AppUpdateChecker.ReleaseCandidate(version = "v6", versionCode = 108),
        )
        assertEquals(1, AppUpdateChecker.chooseNewest(candidates))
    }

    @Test
    fun `names decide when no release states a versionCode`() {
        val candidates = listOf(
            AppUpdateChecker.ReleaseCandidate(version = "v1.9.5", versionCode = null),
            AppUpdateChecker.ReleaseCandidate(version = "v46b24", versionCode = null),
        )
        assertEquals(1, AppUpdateChecker.chooseNewest(candidates))
        assertEquals(-1, AppUpdateChecker.chooseNewest(emptyList()))
    }

    @Test
    fun `a build that calls itself a beta is one`() {
        assertEquals(true, AppUpdateChecker.isBetaBuild("2.0.0-b47v6-beta"))
        assertEquals(true, AppUpdateChecker.isBetaBuild("2.0.0-alpha"))
        assertEquals(true, AppUpdateChecker.isBetaBuild("1.9.1 v46b24"))
        assertEquals(false, AppUpdateChecker.isBetaBuild("2.0.0"))
        assertEquals(false, AppUpdateChecker.isBetaBuild("1.9.1"))
    }

    @Test
    fun `a beta build follows its own line whatever the switch says`() {
        // Every release this fork publishes is a pre-release, so a beta install
        // reading the stable channel can never be offered anything newer — a
        // stored "off" left b47v6 without the b47v7 prompt.
        assertEquals(true, AppUpdateChecker.followsBetas(false, "2.0.0-b47v6-beta"))
        assertEquals(true, AppUpdateChecker.followsBetas(false, "2.0.0-b47v7-beta"))
        assertEquals(true, AppUpdateChecker.followsBetas(true, "2.0.0"))
        // A stable build still follows its switch.
        assertEquals(false, AppUpdateChecker.followsBetas(false, "2.0.0"))
    }

    @Test
    fun `a stamp from the future does not throttle the check`() {
        val now = 1_700_000_000_000L
        // A clock that was ahead when the last check ran leaves a future stamp;
        // trusting it silenced updates until the phone's date caught up.
        assertEquals(true, AppUpdateChecker.checkDue(now, now + 86_400_000L, force = false))
        assertEquals(false, AppUpdateChecker.checkDue(now, now - 60_000L, force = false))
        assertEquals(true, AppUpdateChecker.checkDue(now, now - 16 * 60_000L, force = false))
        assertEquals(true, AppUpdateChecker.checkDue(now, now, force = true))
    }
}
