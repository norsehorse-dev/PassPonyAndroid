package com.passpony.android.store

/**
 * Screenshot-grade demo store: enough folders and entries to look
 * lived-in, TOTP on several so the ring shows, usernames and urls on
 * most. Every credential and every name is made up; nothing here is a
 * real person or account. The same data as PassPony iOS's
 * AppModel.seedDemoStore, so the two apps show identical demo data.
 * Written only by debug builds (see AppViewModel).
 */
object DemoSeed {
    /**
     * True when the store at [root] is a git repository with a remote:
     * a clone, or a store that has been published. Such a store is
     * someone's real one and is never seeded. Read from git's own config
     * file, so it needs no open repository.
     */
    fun hasRemote(root: java.io.File): Boolean = hasRemote(
        runCatching { java.io.File(root, ".git/config").readText() }.getOrDefault("")
    )

    fun hasRemote(gitConfig: String): Boolean =
        gitConfig.lineSequence().any { it.trim().startsWith("[remote ") }

    val ENTRIES: List<Pair<String, String>> = listOf(
        "web/github.com" to "tr0ut-mantle-vivid-42\nusername: pony\nurl: github.com\notpauth://totp/GitHub:pony?secret=JBSWY3DPEHPK3PXP&issuer=GitHub\n",
        "web/gitlab.com" to "brindle-ox-cardigan-7\nusername: pony\nurl: gitlab.com\n",
        "web/google.com" to "quartz-lantern-mirth-19\nusername: pony.rider\notpauth://totp/Google:pony.rider?secret=NBSWY3DPO5XXE3DE&issuer=Google\n",
        "web/amazon.com" to "saddle-comet-birch-88\nusername: pony@example.com\nurl: amazon.com\n",
        "web/netflix.com" to "velvet-abacus-north-3\nusername: pony@example.com\n",
        "web/reddit.com" to "gable-onyx-pretzel-51\nusername: pony_rider\n",
        "web/wikipedia.org" to "ember-latch-copper-24\nusername: PonyRider\n",
        "mail/fastmail.com" to "battery-staple-orchard-6\nusername: pony@example.com\notpauth://totp/Fastmail:pony?secret=MFRGGZDFMZTWQ2LK&issuer=Fastmail\n",
        "mail/proton.me" to "walnut-frost-gallop-77\nusername: pony@proton.me\n",
        "finance/paypal.com" to "cinder-maple-quill-30\nusername: pony@example.com\notpauth://totp/PayPal:pony?secret=JBSWY3DPEHPK3PXQ&issuer=PayPal\n",
        "finance/wise.com" to "harbor-tulip-anvil-12\nusername: pony@example.com\n",
        "finance/bank.example" to "hunter2-but-much-longer\nurl: bank.example\nnote: ask branch for wire limits\n",
        "work/vpn" to "juniper-cobalt-relay-9\nusername: ppony\n",
        "work/slack.com" to "pommel-drift-signal-64\nusername: pony@example.com\nurl: slack.com\n",
        "work/jira.example.com" to "griffin-mortar-plume-28\nusername: ppony\n",
        // OTP-only: the URI is the whole entry, the shape `pass otp insert` writes.
        "work/vpn-2fa" to "otpauth://totp/Work%20VPN:ppony?secret=JBSWY3DPEHPK3PXQ&issuer=Work%20VPN\n",
        "wifi/home" to "pony-passphrase-9000\n",
        "wifi/office" to "stable-gateway-4242\n",
        "dev/registry.example.com" to "tarpit-nimbus-octave-55\nusername: pony-dev\n",
    )
}
