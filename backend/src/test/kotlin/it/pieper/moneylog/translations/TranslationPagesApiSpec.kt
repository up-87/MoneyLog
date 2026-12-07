package it.pieper.moneylog.translations

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TranslationPagesApiSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var translations: TranslationService

    init {
        test("a page's text comes as Markdown, read anew each time, the folder's file over MoneyLog's own") {
            mockMvc.perform(get("/public/translations/de/pages/help")).andExpect(status().isOk).andReturn().response.let {
                it.contentType!! shouldStartWith "text/markdown"
                it.getHeader("Cache-Control")!! shouldContain "no-cache"
                it.getContentAsString(Charsets.UTF_8) shouldStartWith "# Hilfe"
            }

            translations.write("i18n/legal.de.md", "# Impressum im Ordner\n".toByteArray())
            try {
                mockMvc.perform(get("/public/translations/de/pages/legal")).andExpect(status().isOk)
                    .andReturn().response.getContentAsString(Charsets.UTF_8) shouldBe "# Impressum im Ordner\n"
            } finally {
                translations.delete("i18n/legal.de.md")
            }
            mockMvc.perform(get("/public/translations/de/pages/legal")).andExpect(status().isOk)
                .andReturn().response.getContentAsString(Charsets.UTF_8) shouldBe translations.page("de", "legal")
        }

        test("a page or language there is not is 404") {
            mockMvc.perform(get("/public/translations/de/pages/nope")).andExpect(status().isNotFound)
            mockMvc.perform(get("/public/translations/xx/pages/help")).andExpect(status().isNotFound)
        }
    }
}
