package com.bioos.ui

import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString

/** Przy błędzie asercji dopisuje do komunikatu drzewo elementów ekranu (łatwiejsza diagnoza testów interfejsu). */
fun AndroidComposeTestRule<*, *>.withTree(block: () -> Unit) {
    try {
        block()
    } catch (e: Throwable) {
        throw AssertionError((e.message ?: "") + "\n--- DRZEWO ---\n" + onRoot().printToString(4000), e)
    }
}
