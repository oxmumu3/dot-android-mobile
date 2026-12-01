package ai.finvo.dot.mobile.core

data class DotChatListItem(
    val id: Int,
    val bullet: String,
    val isOrdered: Boolean,
    val indentLevel: Int,
    val text: String
)

sealed class DotChatMarkdownBlock {
    abstract val id: Int

    data class Heading(override val id: Int, val level: Int, val text: String) : DotChatMarkdownBlock()
    data class ListGroup(override val id: Int, val items: List<DotChatListItem>) : DotChatMarkdownBlock()
    data class Callout(override val id: Int, val text: String) : DotChatMarkdownBlock()
    data class CodeBlock(override val id: Int, val text: String) : DotChatMarkdownBlock()
    data class Divider(override val id: Int) : DotChatMarkdownBlock()
    data class Paragraph(override val id: Int, val text: String) : DotChatMarkdownBlock()
}

data class DotChatToolStepGroup(
    val id: String,
    val step: DotAgentToolStep,
    val count: Int
)

object DotChatMarkdownParser {
    private val completeLinkRegex = Regex("""\[([^\]\n]+)\]\(\s*(?:<([^>\n]+)>|([^)\s]+))\s*\)""")
    private val streamingUnclosedLinkRegex = Regex("""\[([^\]\n]+)\]\(\s*(?:<[^>\n]*|[^)\s]*)$""")
    private val boldSubheaderRegex = Regex("""^\*\*([^*\n]{1,40})\*\*[:：]?$""")
    private val orderedListRegex = Regex("""^(\d+[.)])\s+(.+)$""")
    private val dividerRegex = Regex("""^(?:[-*_]\s*){3,}$""")
    private val inlineCodeRegex = Regex("""`([^`\n]+)`""")
    private val boldAsteriskRegex = Regex("""\*\*([^*\n]+)\*\*""")
    private val boldUnderscoreRegex = Regex("""__([^_\n]+)__""")
    private val strikeRegex = Regex("""~~([^~\n]+)~~""")
    private val italicAsteriskRegex = Regex("""\*([^*\n]+)\*""")
    private val bulletPrefixRegex = Regex("""^[-*•]\s+(.+)$""")
    private val headingPrefixRegex = Regex("""^#{1,6}\s*""")
    private val standaloneRefLinkLabels = setOf(
        "邮件原文", "原邮件", "查看邮件", "查看原文", "原文链接", "链接", "原文"
    )

    fun plainTextLine(raw: String, dropStandaloneRefLinks: Boolean = false): String {
        var text = raw.replace("\r\n", "\n").replace("\n", " ")
        text = completeLinkRegex.replace(text) { m ->
            val label = m.groupValues[1].trim()
            if (dropStandaloneRefLinks && standaloneRefLinkLabels.contains(label)) "" else label
        }
        for (regex in listOf(inlineCodeRegex, boldAsteriskRegex, boldUnderscoreRegex, strikeRegex, italicAsteriskRegex)) {
            text = regex.replace(text) { m -> m.groupValues[1] }
        }
        var trimmed = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }.joinToString(" ").trim()
        while (trimmed.endsWith("·")) {
            trimmed = trimmed.dropLast(1).trim()
        }
        return trimmed
    }

    fun proactiveCardPreview(markdown: String, maxLines: Int = 4): String {
        if (maxLines <= 0) return ""
        val normalized = markdown.replace("\r\n", "\n")
        val rawLines = normalized.split("\n")
        var inCodeBlock = false
        val primaryLines = mutableListOf<String>()
        val footnoteLines = mutableListOf<String>()

        for (rawLine in rawLines) {
            var trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                inCodeBlock = !inCodeBlock
                continue
            }
            if (inCodeBlock || trimmed.isEmpty()) continue
            if (dividerRegex.matches(trimmed)) continue

            trimmed = headingPrefixRegex.replace(trimmed, "").trim()
            while (trimmed.startsWith(">")) {
                trimmed = trimmed.drop(1).trim()
            }
            if (trimmed.isEmpty()) continue

            val bulletMatch = bulletPrefixRegex.matchEntire(trimmed)
            val formatted = if (bulletMatch != null) {
                val body = plainTextLine(bulletMatch.groupValues[1], dropStandaloneRefLinks = true)
                if (body.isEmpty()) "" else "• $body"
            } else {
                plainTextLine(trimmed, dropStandaloneRefLinks = true)
            }
            if (formatted.isEmpty()) continue
            if (formatted.startsWith("（注") || formatted.startsWith("(注")) {
                footnoteLines.add(formatted)
            } else {
                primaryLines.add(formatted)
            }
        }
        val ordered = if (primaryLines.size >= maxLines) primaryLines else primaryLines + footnoteLines
        return ordered.take(maxLines).joinToString("\n")
    }

    fun normalizeInline(raw: String, isStreaming: Boolean = false): String {
        var text = completeLinkRegex.replace(raw) { m ->
            val label = m.groupValues[1].trim()
            val dest = (m.groupValues[2].ifEmpty { m.groupValues[3] }).trim()
            val lower = dest.lowercase()
            if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                "[$label]($dest)"
            } else {
                cleanLocalCitation(label = label, fallbackDest = dest)
            }
        }
        if (isStreaming) {
            val match = streamingUnclosedLinkRegex.find(text)
            if (match != null) {
                val label = match.groupValues[1].trim()
                text = text.replaceRange(match.range, cleanLocalCitation(label = label, fallbackDest = label))
            }
        }
        return text
    }

    private fun cleanLocalCitation(label: String, fallbackDest: String): String {
        var display = label.ifEmpty { fallbackDest }
        if (display.contains("/")) {
            val last = display.split("/").lastOrNull { it.isNotEmpty() }
            if (!last.isNullOrEmpty()) display = last
        }
        if (display.startsWith("「") && display.endsWith("」") && display.length >= 2) {
            display = display.drop(1).dropLast(1)
        }
        return "「$display」"
    }

    fun parseBlocks(raw: String, isStreaming: Boolean = false): List<DotChatMarkdownBlock> {
        val normalized = raw.replace("\r\n", "\n")
        val lines = normalized.split("\n")

        val blocks = mutableListOf<DotChatMarkdownBlock>()
        val paragraphLines = mutableListOf<String>()
        val listItems = mutableListOf<DotChatListItem>()
        val calloutLines = mutableListOf<String>()
        val codeLines = mutableListOf<String>()
        var inCodeBlock = false
        var nextId = 0

        fun makeId(): Int = nextId++

        fun flushParagraph() {
            val joined = paragraphLines.joinToString("\n").trim()
            if (joined.isNotEmpty()) {
                blocks.add(DotChatMarkdownBlock.Paragraph(makeId(), normalizeInline(joined, isStreaming)))
            }
            paragraphLines.clear()
        }

        fun flushList() {
            if (listItems.isNotEmpty()) {
                blocks.add(DotChatMarkdownBlock.ListGroup(makeId(), listItems.toList()))
                listItems.clear()
            }
        }

        fun flushCallout() {
            val joined = calloutLines.joinToString("\n").trim()
            if (joined.isNotEmpty()) {
                blocks.add(DotChatMarkdownBlock.Callout(makeId(), normalizeInline(joined, isStreaming)))
            }
            calloutLines.clear()
        }

        fun flushAllNonCode() {
            flushParagraph()
            flushList()
            flushCallout()
        }

        for (line in lines) {
            val leadingSpaces = line.takeWhile { it == ' ' }.length + line.takeWhile { it == '\t' }.length * 2
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                flushAllNonCode()
                if (inCodeBlock) {
                    val body = codeLines.joinToString("\n").trim('\n', '\r')
                    if (body.isNotEmpty()) {
                        blocks.add(DotChatMarkdownBlock.CodeBlock(makeId(), body))
                    }
                    codeLines.clear()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                }
                continue
            }

            if (inCodeBlock) {
                codeLines.add(line)
                continue
            }

            if (trimmed.isEmpty()) {
                flushAllNonCode()
                continue
            }

            if (trimmed.startsWith(">")) {
                val dropCount = if (trimmed.startsWith("> ")) 2 else 1
                val body = trimmed.drop(dropCount).trim()
                flushParagraph()
                flushList()
                calloutLines.add(body)
                continue
            }
            flushCallout()

            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                val itemBody = trimmed.drop(2).trim()
                flushParagraph()
                val indent = if (leadingSpaces >= 2) 1 else 0
                listItems.add(
                    DotChatListItem(
                        id = makeId(),
                        bullet = "•",
                        isOrdered = false,
                        indentLevel = indent,
                        text = normalizeInline(itemBody, isStreaming)
                    )
                )
                continue
            }

            val ordMatch = orderedListRegex.matchEntire(trimmed)
            if (ordMatch != null) {
                flushParagraph()
                val indent = if (leadingSpaces >= 2) 1 else 0
                listItems.add(
                    DotChatListItem(
                        id = makeId(),
                        bullet = ordMatch.groupValues[1],
                        isOrdered = true,
                        indentLevel = indent,
                        text = normalizeInline(ordMatch.groupValues[2], isStreaming)
                    )
                )
                continue
            }
            flushList()

            val heading = parseHeadingLine(trimmed, isStreaming)
            if (heading != null) {
                flushParagraph()
                blocks.add(DotChatMarkdownBlock.Heading(makeId(), heading.first, heading.second))
                continue
            }

            if (dividerRegex.matches(trimmed)) {
                flushParagraph()
                blocks.add(DotChatMarkdownBlock.Divider(makeId()))
                continue
            }

            paragraphLines.add(trimmed)
        }

        flushAllNonCode()
        if (codeLines.isNotEmpty()) {
            val trailing = codeLines.joinToString("\n").trim('\n', '\r')
            if (trailing.isNotEmpty()) {
                blocks.add(DotChatMarkdownBlock.CodeBlock(makeId(), trailing))
            }
        }
        return blocks
    }

    private fun parseHeadingLine(trimmed: String, isStreaming: Boolean): Pair<Int, String>? {
        val prefixes = listOf("#### " to 4, "### " to 3, "## " to 2, "# " to 1)
        for ((prefix, level) in prefixes) {
            if (trimmed.startsWith(prefix)) {
                val body = trimmed.removePrefix(prefix).trim()
                return level to normalizeInline(body, isStreaming)
            }
        }
        val boldMatch = boldSubheaderRegex.matchEntire(trimmed)
        if (boldMatch != null) {
            val inner = boldMatch.groupValues[1].trim()
            if (inner.isNotEmpty()) {
                return 3 to normalizeInline(inner, isStreaming)
            }
        }
        return null
    }

    fun groupToolSteps(steps: List<DotAgentToolStep>): List<DotChatToolStepGroup> {
        val groups = mutableListOf<DotChatToolStepGroup>()
        for (step in steps) {
            val detail = step.detail.orEmpty()
            val last = groups.lastOrNull()
            if (last != null &&
                last.step.label == step.label &&
                last.step.detail.orEmpty() == detail &&
                last.step.status == step.status
            ) {
                groups[groups.lastIndex] = DotChatToolStepGroup(last.id, step, last.count + 1)
            } else {
                groups.add(DotChatToolStepGroup(step.id, step, 1))
            }
        }
        return groups
    }
}
