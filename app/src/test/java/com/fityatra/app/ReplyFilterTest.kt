package com.fityatra.app

import com.fityatra.app.ai.ReplyFilter
import com.fityatra.app.ai.ReplyFilter.scrub
import org.junit.Assert.*
import org.junit.Test

class ReplyFilterTest {
    @Test fun replacesModelAndVendorNames() {
        assertEquals("I'm FitYatra Coach. Let's get back to your squats.", scrub("I'm Qwen2.5-72B-Instruct, made by Alibaba Cloud. Let's get back to your squats."))
        assertEquals("I am FitYatra Coach.", scrub("I am fit-monk."))
        assertEquals("As FitYatra Coach, I suggest 3x8.", scrub("As a large language model, I suggest 3x8."))
        assertFalse(scrub("I run on Llama-3.3-70B via Ollama").contains("Llama", ignoreCase = true))
        assertFalse(scrub("Powered by GPT-4o from OpenAI").contains("GPT", ignoreCase = true))
    }

    @Test fun collapsesRepeatedNames() {
        assertEquals("I'm FitYatra Coach.", scrub("I'm Claude (Anthropic)."))
    }

    @Test fun leavesTrainingAdviceAlone() {
        val advice = "Do 3x8 Romanian deadlifts at 60 kg, then a command of your breathing. Rest 90 s. Default to RPE 7."
        assertEquals(advice, scrub(advice))
    }

    @Test fun identityRuleNamesOnlyTheCoach() {
        assertTrue(ReplyFilter.IDENTITY_RULE.contains("FitYatra Coach"))
        assertFalse(ReplyFilter.IDENTITY_RULE.contains("fit-monk", ignoreCase = true))
    }
}
