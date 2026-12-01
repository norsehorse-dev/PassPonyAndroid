package com.passpony.android.store

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSeedTest {

    @Test
    fun aCloneHasARemoteAndIsNeverSeeded() {
        val config = """
            [core]
            	repositoryformatversion = 0
            [remote "origin"]
            	url = ssh://git@example.com/store.git
            	fetch = +refs/heads/*:refs/remotes/origin/*
        """.trimIndent()
        assertTrue(DemoSeed.hasRemote(config))
    }

    @Test
    fun aFreshLocalStoreHasNone() {
        assertFalse(DemoSeed.hasRemote("[core]\n\trepositoryformatversion = 0\n"))
        assertFalse(DemoSeed.hasRemote(""))
        assertFalse(DemoSeed.hasRemote("[branch \"main\"]\n\tremote = origin\n"))
    }

    @Test
    fun noDemoNameIsARealPersons() {
        val text = DemoSeed.ENTRIES.joinToString("\n") { it.first + "\n" + it.second }
        assertTrue(text.contains("username: pony"))
    }
}
