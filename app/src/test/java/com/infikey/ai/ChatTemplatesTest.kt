package com.infikey.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prompt shaping decides what the model actually sees — test all three templates. */
class ChatTemplatesTest {

    @Test
    fun `detect picks template from metadata and name`() {
        assertEquals(ChatTemplates.LFM2, ChatTemplates.detect(null, "LFM2.5-1.2B-Instruct"))
        assertEquals(ChatTemplates.CHATML, ChatTemplates.detect("im_start", "anything"))
        assertEquals(ChatTemplates.LLAMA3, ChatTemplates.detect("[INST]", "anything"))
        assertEquals(ChatTemplates.LLAMA3, ChatTemplates.detect(null, "meta-llama-3-8b"))
        assertEquals(ChatTemplates.CHATML, ChatTemplates.detect(null, "mystery-model"))
    }

    @Test
    fun `apply builds LFM2 prompt`() {
        val p = ChatTemplates.apply(null, "LFM2.5-1.2B-Instruct", listOf(
            ChatMessage.system("sys"), ChatMessage.user("hi")))
        assertTrue(p.startsWith("<|startoftext|>"))
        assertTrue(p.contains("To: system"))
        assertTrue(p.contains("To: user"))
        assertTrue(p.contains("<|from:assistant"))
    }

    @Test
    fun `apply builds chatml prompt`() {
        val p = ChatTemplates.apply(null, "mystery", listOf(ChatMessage.user("hi")))
        assertTrue(p.contains("<|im_start|>user"))
        assertTrue(p.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun `apply builds llama3 prompt`() {
        val p = ChatTemplates.apply(null, "meta-llama-3-8b", listOf(ChatMessage.user("hi")))
        assertTrue(p.contains("<|start_header_id|>user<|end_header_id|>"))
        assertTrue(p.endsWith("<|start_header_id|>assistant<|end_header_id|>\n\n"))
    }
}
