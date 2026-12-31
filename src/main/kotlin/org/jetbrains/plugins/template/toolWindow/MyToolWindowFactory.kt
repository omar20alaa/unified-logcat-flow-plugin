package org.jetbrains.plugins.template.toolWindow

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.JBColor
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Insets
import java.util.IdentityHashMap
import java.util.concurrent.ArrayBlockingQueue
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListCellRenderer
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.plaf.basic.BasicArrowButton
import javax.swing.JCheckBox
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.JTextComponent

class MyToolWindowFactory : ToolWindowFactory {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val adbPath = AdbManager.findAdb() ?: "adb"
        val logcatManager = LogcatManager()
        val httpAggregator = HttpLogAggregator()
        val pendingLogs = ArrayBlockingQueue<LogEntry>(10000)
        val entries = mutableListOf<LogEntry>()
        val httpEditors = IdentityHashMap<LogEntry, JEditorPane>()

        var isCapturing = false

        var savedScrollValue = 0
        var wasAtBottomBeforeRebuild = false

        val white = JBColor.namedColor(
            "Panel.background", JBColor(Color(250, 250, 250), Color(43, 43, 43))
        )
        val black = JBColor.namedColor(
            "Label.foreground", JBColor(Color(45, 45, 45), Color(220, 220, 220))
        )
        val secondary = JBColor.namedColor(
            "Label.disabledForeground", JBColor(Color(115, 115, 115), Color(150, 150, 150))
        )
        val borderColor = JBColor.namedColor(
            "Borders.color", JBColor(Color(220, 224, 230), Color(75, 75, 75))
        )
        val blue = JBColor.namedColor(
            "Component.focusColor", JBColor(Color(40, 105, 185), Color(90, 150, 220))
        )
        val green = JBColor(Color(35, 135, 85), Color(105, 190, 135))
        val orange = JBColor(Color(190, 125, 25), Color(225, 170, 85))
        val red = JBColor(Color(190, 55, 55), Color(235, 115, 115))
        val purple = JBColor(Color(125, 85, 170), Color(175, 145, 210))
        val inputBackground = JBColor.namedColor(
            "TextField.background", JBColor(Color.WHITE, Color(60, 63, 65))
        )
        val inputForeground = JBColor.namedColor("TextField.foreground", black)
        val subtleBackground = JBColor.namedColor(
            "EditorPane.background", JBColor(Color(246, 247, 249), Color(50, 50, 50))
        )

        fun htmlColor(color: Color): String =
            String.format("#%02X%02X%02X", color.red, color.green, color.blue)

        fun styleButton(
            button: JButton, accent: Color, primary: Boolean = false, danger: Boolean = false
        ) {
            button.apply {
                font = Font("Dialog", Font.BOLD, 12)
                isFocusPainted = false
                cursor = java.awt.Cursor.getPredefinedCursor(
                    java.awt.Cursor.HAND_CURSOR
                )
                margin = Insets(7, 15, 7, 15)

                if (primary || danger) {
                    background = accent
                    foreground = Color.WHITE
                } else {
                    background = white
                    foreground = accent
                }
            }
        }

        fun styleInput(field: JTextField) {
            val normalBorder = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor, 1, true),
                BorderFactory.createEmptyBorder(5, 9, 5, 9)
            )
            val focusedBorder = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(blue, 1, true),
                BorderFactory.createEmptyBorder(5, 9, 5, 9)
            )
            field.apply {
                background = inputBackground
                foreground = inputForeground
                caretColor = blue
                selectionColor = blue
                selectedTextColor = Color.WHITE
                font = Font("Dialog", Font.PLAIN, 12)
                border = normalBorder
                addFocusListener(object : java.awt.event.FocusAdapter() {
                    override fun focusGained(e: java.awt.event.FocusEvent) {
                        border = focusedBorder
                    }

                    override fun focusLost(e: java.awt.event.FocusEvent) {
                        border = normalBorder
                    }
                })
            }
        }

        fun styleCheckBox(checkBox: JCheckBox, color: Color) {
            checkBox.apply {
                foreground = color
                background = white
                font = Font("Dialog", Font.PLAIN, 12)

                isOpaque = false
                isFocusPainted = false
                isBorderPainted = false
                isContentAreaFilled = false
                isRolloverEnabled = false

                cursor = java.awt.Cursor.getDefaultCursor()
                border = BorderFactory.createEmptyBorder(4, 5, 4, 5)
            }
        }

        val root = JPanel(BorderLayout(0, 8)).apply {
            background = white
            isOpaque = true
            border = BorderFactory.createEmptyBorder(8, 8, 8, 8)
        }

        val deviceCombo = JComboBox<AdbDevice>().apply {
            preferredSize = Dimension(220, 30)
            background = inputBackground
            foreground = inputForeground
            font = Font("Dialog", Font.PLAIN, 12)
            border = BorderFactory.createLineBorder(borderColor, 1, true)
            isFocusable = true
            renderer = DefaultListCellRenderer().apply {
                background = inputBackground
                foreground = inputForeground
            }
        }

        val appModel = DefaultListModel<String>()
        val allApps = mutableListOf<String>()
        val selectedAppPackages = linkedSetOf<String>()
        var isUpdatingAppList = false

        val appSearchField = JTextField().apply {
            preferredSize = Dimension(235, 30)
            toolTipText = "Search applications"
        }
        styleInput(appSearchField)
        val appList = JList(appModel).apply {
            selectionBackground = JBColor(
                Color(225, 235, 248), Color(65, 75, 90)
            )
            selectionForeground = black
            isFocusable = false
            selectionMode = ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
            background = white
            foreground = black
            font = Font("Dialog", Font.PLAIN, 12)
            visibleRowCount = 5
            fixedCellHeight = 29
            border = BorderFactory.createEmptyBorder(3, 3, 3, 3)
            cellRenderer = object : DefaultListCellRenderer() {

                override fun getListCellRendererComponent(
                    list: JList<*>?,
                    value: Any?,
                    index: Int,
                    isSelected: Boolean,
                    cellHasFocus: Boolean
                ): java.awt.Component {

                    val item = super.getListCellRendererComponent(
                        list, value, index, isSelected, cellHasFocus
                    ) as JLabel

                    item.isOpaque = true

                    item.background = if (isSelected) {
                        JBColor(
                            Color(225, 235, 248), Color(65, 75, 90)
                        )
                    } else {
                        white
                    }

                    item.foreground = black
                    item.border = BorderFactory.createEmptyBorder(0, 9, 0, 9)
                    item.font = Font("Dialog", Font.PLAIN, 12)

                    return item
                }
            }
        }

        val appScroll = JScrollPane(appList).apply {
            preferredSize = Dimension(235, 160)
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor, 1, true),
                BorderFactory.createEmptyBorder(2, 2, 2, 2)
            )
            viewport.background = white
            background = white
        }

        fun filterApps() {
            val query = appSearchField.text.trim()

            isUpdatingAppList = true

            try {
                appModel.clear()

                allApps
                    .filter { it.contains(query, ignoreCase = true) }
                    .forEach { appModel.addElement(it) }

                val selectedIndices = (0 until appModel.size())
                    .filter { appModel.getElementAt(it) in selectedAppPackages }
                    .toIntArray()

                appList.selectedIndices = selectedIndices
            } finally {
                isUpdatingAppList = false
            }
        }

        val statusLabel = JLabel("Ready").apply {
            foreground = secondary
            font = Font("Dialog", Font.PLAIN, 12)
        }

        val searchField = JTextField().apply {
            preferredSize = Dimension(210, 30)
            toolTipText = "Search logs"
        }
        styleInput(searchField)

        /**
         * Match while ignoring punctuation and whitespace, but retain original offsets
         * so highlighting is applied to the exact text shown in the log.
         */
        fun findSearchRanges(text: String, query: String): List<IntRange> {
            val normalizedQuery = query.filter { it.isLetterOrDigit() }.lowercase()
            if (normalizedQuery.isEmpty() || text.isEmpty()) return emptyList()

            val normalizedText = StringBuilder()
            val originalIndexes = ArrayList<Int>()

            text.forEachIndexed { index, character ->
                if (character.isLetterOrDigit()) {
                    normalizedText.append(character.lowercaseChar())
                    originalIndexes.add(index)
                }
            }

            val haystack = normalizedText.toString()
            val ranges = mutableListOf<IntRange>()
            var fromIndex = 0

            while (fromIndex <= haystack.length - normalizedQuery.length) {
                val matchStart = haystack.indexOf(normalizedQuery, fromIndex)
                if (matchStart < 0) break

                val matchEnd = matchStart + normalizedQuery.length - 1
                ranges.add(originalIndexes[matchStart]..originalIndexes[matchEnd])
                fromIndex = matchStart + normalizedQuery.length
            }

            return ranges
        }

        class SearchMatch(
            val owner: LogEntry,
            val component: JTextComponent,
            val start: Int,
            val end: Int
        ) {
            var highlight: Any? = null
        }

        val searchMatches = mutableListOf<SearchMatch>()
        var currentMatch: SearchMatch? = null
        var jumpToFirstMatch = false

        // Yellow for all matches, orange for the current one.
        val normalPainter = javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(
            JBColor(Color(255, 225, 120), Color(105, 82, 35))
        )
        val currentPainter = javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(
            JBColor(Color(255, 140, 0), Color(200, 95, 0))
        )

        val searchResultLabel = JLabel("0 results").apply {
            foreground = secondary
            font = Font("Dialog", Font.PLAIN, 11)
        }

        fun updateSearchResultLabel() {
            val index = searchMatches.indexOfFirst { it === currentMatch }
            searchResultLabel.text = if (index >= 0) {
                "${index + 1} of ${searchMatches.size}"
            } else {
                "${searchMatches.size} results"
            }
        }

        fun paintMatch(match: SearchMatch, isCurrent: Boolean) {
            val highlighter = match.component.highlighter
            match.highlight?.let { highlighter.removeHighlight(it) }
            match.highlight = highlighter.addHighlight(
                match.start, match.end, if (isCurrent) currentPainter else normalPainter
            )
        }

        fun registerMatches(component: JTextComponent, entry: LogEntry) {
            val document = component.document
            val text = document.getText(0, document.length)

            findSearchRanges(text, searchField.text).forEach { range ->
                val match = SearchMatch(entry, component, range.first, range.last + 1)
                searchMatches.add(match)
                paintMatch(match, false)
            }
        }

        fun clearSearchMatches(owner: LogEntry? = null) {
            if (owner == null || currentMatch?.owner === owner) currentMatch = null

            if (owner == null) {
                searchMatches.clear()
            } else {
                searchMatches.removeAll { it.owner === owner }
            }
            updateSearchResultLabel()
        }

        fun navigateSearch(direction: Int) {
            if (searchMatches.isEmpty()) return

            val oldIndex = searchMatches.indexOfFirst { it === currentMatch }
            val newIndex = when {
                oldIndex >= 0 ->
                    (oldIndex + direction + searchMatches.size) % searchMatches.size

                direction > 0 -> 0
                else -> searchMatches.lastIndex
            }

            currentMatch?.let { paintMatch(it, false) }

            val match = searchMatches[newIndex]
            currentMatch = match
            paintMatch(match, true)

            match.component.modelToView2D(match.start)?.bounds?.let {
                match.component.scrollRectToVisible(it)
            }
            updateSearchResultLabel()
        }

        val previousSearchButton = BasicArrowButton(
            javax.swing.SwingConstants.NORTH,
            white,
            borderColor,
            blue,
            blue
        ).apply {
            preferredSize = Dimension(34, 30)
            minimumSize = Dimension(34, 30)
            toolTipText = "Previous match (Shift+Enter)"
            isFocusable = false
            cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        }

        val nextSearchButton = BasicArrowButton(
            javax.swing.SwingConstants.SOUTH,
            white,
            borderColor,
            blue,
            blue
        ).apply {
            preferredSize = Dimension(34, 30)
            minimumSize = Dimension(34, 30)
            toolTipText = "Next match (Enter)"
            isFocusable = false
            cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        }

        previousSearchButton.addActionListener { navigateSearch(-1) }
        nextSearchButton.addActionListener { navigateSearch(1) }

        searchField.addKeyListener(object : java.awt.event.KeyAdapter() {
            override fun keyPressed(e: java.awt.event.KeyEvent) {
                if (e.keyCode == java.awt.event.KeyEvent.VK_ENTER) {
                    navigateSearch(if (e.isShiftDown) -1 else 1)
                    e.consume()
                }
            }
        })

        val levelFilters = linkedMapOf(
            "V" to JCheckBox("V", false),
            "D" to JCheckBox("D", true),
            "I" to JCheckBox("I", false),
            "W" to JCheckBox("W", false),
            "E" to JCheckBox("E", true)
        )

        val levelColors = mapOf(
            "V" to secondary, "D" to blue, "I" to green, "W" to orange, "E" to red
        )

        levelFilters.forEach { (level, checkBox) ->
            styleCheckBox(checkBox, levelColors[level] ?: black)
        }

        val hideNoiseCheckBox = JCheckBox("Hide System Noise", true)
        styleCheckBox(hideNoiseCheckBox, secondary)

        val refreshDevicesButton = JButton("Refresh").apply {
            styleButton(this, blue)
            preferredSize = Dimension(105, 34)
            minimumSize = Dimension(105, 34)
        }

        val loadAppsButton = JButton("Load Apps").apply {
            styleButton(this, purple)
            preferredSize = Dimension(115, 34)
            minimumSize = Dimension(115, 34)
        }

        val startButton = JButton("Start").apply {
            preferredSize = Dimension(100, 34)
            styleButton(this, green)
        }

        val clearButton = JButton("Clear").apply {
            preferredSize = Dimension(100, 34)
            styleButton(this, red)
        }

        val timelinePanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = white
            isOpaque = true
        }

        var lastGroupKey: String? = null
        var lastMessagesPanel: JPanel? = null
        var isRebuildingTimeline = false
        var rebuildEntries: List<LogEntry> = emptyList()
        var rebuildIndex = 0
        lateinit var rebuildTimer: Timer

        val timelineScroll = JScrollPane(timelinePanel).apply {
            border = BorderFactory.createEmptyBorder()
            viewport.background = white
            background = white
            verticalScrollBar.unitIncrement = 20
        }

        fun escapeHtml(value: String): String =
            value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;")

        val jsonToken = Regex(
            """("[^"\\]*+(?:\\.[^"\\]*+)*+")(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?"""
        )

        fun highlightJson(json: String): String {
            val result = StringBuilder()
            var last = 0

            jsonToken.findAll(json).forEach { match ->
                result.append(escapeHtml(json.substring(last, match.range.first)))

                val string = match.groups[1]?.value
                val colon = match.groups[2]?.value
                val jsonKeyColor =
                    JBColor(Color(0, 112, 204), Color(135, 206, 240))
                val jsonStringColor =
                    JBColor(Color(123, 31, 162), Color(190, 165, 232))
                val jsonNumberColor = JBColor(Color(194, 24, 116), Color(240, 140, 195))
                val jsonLiteralColor =
                    JBColor(Color(213, 0, 0), Color(240, 125, 125))

                val color = when {
                    colon != null -> jsonKeyColor
                    string != null -> jsonStringColor
                    match.groups[3] != null -> jsonLiteralColor
                    else -> jsonNumberColor
                }

                result.append("<span style=\"color:${htmlColor(color)};\">")
                    .append(escapeHtml(string ?: match.value))
                    .append("</span>")
                    .append(colon.orEmpty())

                last = match.range.last + 1
            }

            result.append(escapeHtml(json.substring(last)))
            return result.toString()
        }

        fun levelColor(level: String): Color = levelColors[level] ?: secondary

        fun createLevelBadge(level: String): JLabel {
            val color = levelColor(level)
            return JLabel(level).apply {
                foreground = color
                background = Color(color.red, color.green, color.blue, 22)
                isOpaque = true
                horizontalAlignment = JLabel.CENTER
                font = Font("Dialog", Font.BOLD, 12)
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(color, 1, true),
                    BorderFactory.createEmptyBorder(2, 7, 2, 7)
                )
            }
        }


        fun renderHttpHtml(message: String): String {
            class HttpSection(val title: String) {
                var headline = ""
                val headers = mutableListOf<Pair<String, String>>()
                val body = StringBuilder()
            }

            val sections = mutableListOf<HttpSection>()
            var current: HttpSection? = null
            var readingBody = false

            message.lines().forEach { rawLine ->
                val line = rawLine.trim()
                val trimmed = line.trim()

                when {
                    trimmed == "REQUEST" -> {
                        current = HttpSection("REQUEST")
                        sections.add(current!!)
                        readingBody = false
                    }

                    trimmed == "RESPONSE" -> {
                        current = HttpSection("RESPONSE")
                        sections.add(current!!)
                        readingBody = false
                    }

                    trimmed.startsWith("--> END") || trimmed.startsWith("<-- END") -> Unit

                    trimmed.startsWith("--> ") || trimmed.startsWith("<-- ") -> {
                        if (current == null) {
                            current = HttpSection(
                                if (trimmed.startsWith("-->")) "REQUEST" else "RESPONSE"
                            )
                            sections.add(current!!)
                        }
                        current!!.headline = trimmed
                        readingBody = false
                    }

                    current != null && trimmed.isEmpty() -> {
                        if (current!!.headline.isNotEmpty()) {
                            readingBody = true
                        } else if (readingBody && current!!.body.isNotEmpty()) {
                            current!!.body.append("\n")
                        }
                    }

                    current != null -> {
                        if (!readingBody && current!!.headline.isNotEmpty()) {
                            val separator = line.indexOf(':')
                            if (separator > 0 && !line.startsWith("{") && !line.startsWith("[")) {
                                val name = line.substring(0, separator).trim()
                                val value = line.substring(separator + 1).trim()
                                current!!.headers.add(name to value)
                            } else {
                                readingBody = true
                                current!!.body.append(line.trimStart()).append("\n")
                            }
                        } else {
                            if (current!!.body.isNotEmpty()) {
                                current!!.body.append("\n")
                            }
                            current!!.body.append(line.trimStart())
                        }
                    }
                }
            }

            val html = StringBuilder()

            html.append(
                """
        <html><body style="
            background-color:${htmlColor(white)};
            color:${htmlColor(black)};
            font-family:Arial,sans-serif;
            font-size:11px;
            margin:4px;padding:0;">
        """.trimIndent()
            )

            sections.forEach { section ->
                val isRequest = section.title == "REQUEST"
                val sectionColor = htmlColor(
                    if (isRequest) JBColor(Color(20, 80, 160), Color(100, 165, 235))
                    else green
                )

                html.append(
                    """<div style="color:$sectionColor;font-size:13px;font-weight:bold;margin-top:7px;margin-bottom:4px;">${escapeHtml(section.title)}</div>"""
                )

                if (section.headline.isNotEmpty()) {
                    html.append(
                        """<div style="color:$sectionColor;font-size:11px;margin-bottom:5px;"><b>${
                            escapeHtml(section.headline)
                        }</b></div>"""
                    )
                }

                if (section.headers.isNotEmpty()) {
                    val headersTitle = if (isRequest) "REQUEST HEADERS" else "RESPONSE HEADERS"
                    html.append(
                        """<div style="color:${htmlColor(secondary)};font-size:11px;font-weight:bold;margin-top:5px;margin-bottom:3px;">$headersTitle</div>"""
                    )

                    html.append(
                        """<table width="100%" cellpadding="3" cellspacing="0" style="border-collapse:collapse;table-layout:fixed;">"""
                    )

                    section.headers.forEach { (name, value) ->
                        html.append(
                            """<tr><td width="180" style="width:180px;max-width:180px;color:${
                                htmlColor(
                                    black
                                )
                            };font-weight:bold;vertical-align:top;border-bottom:1px solid ${
                                htmlColor(
                                    borderColor
                                )
                            };">${escapeHtml(name)}</td><td style="color:${htmlColor(black)};vertical-align:top;overflow-wrap:anywhere;border-bottom:1px solid ${
                                htmlColor(
                                    borderColor
                                )
                            };">${escapeHtml(value)}</td></tr>"""
                        )
                    }

                    html.append("</table>")
                }

                if (section.body.isNotEmpty()) {
                    val title = if (isRequest) "REQUEST BODY" else "RESPONSE BODY"

                    html.append(
                        """<div style="color:${htmlColor(secondary)};font-size:11px;font-weight:bold;margin-top:7px;margin-bottom:3px;">$title</div>"""
                    )

                    html.append(
                        """<pre style="background-color:${htmlColor(subtleBackground)};color:${
                            htmlColor(
                                black
                            )
                        };padding:6px;font-family:Monospaced;font-size:11px;white-space:pre-wrap;margin:2px 0;">"""
                    )

                    val rawBody = section.body.toString().trim()
                    val json = LogPresentation.formatJson(rawBody.lines().joinToString(""))
                    html.append(
                        if (json != null) highlightJson(json) else escapeHtml(rawBody)
                    )
                    html.append("</pre>")
                }
            }

            html.append("</body></html>")
            return html.toString()
        }

        fun createHttpComponent(entry: LogEntry): JEditorPane {
            val editor = JEditorPane().apply {
                contentType = "text/html"
                isEditable = false
                isFocusable = true

                minimumSize = Dimension(0, 0)
                maximumSize = Dimension(Int.MAX_VALUE, Int.MAX_VALUE)

                putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)

                text = renderHttpHtml(entry.message)
                caretPosition = 0

                selectionColor = JBColor.namedColor(
                    "TextArea.selectionBackground",
                    JBColor(Color(180, 210, 245), Color(70, 95, 125))
                )

                selectedTextColor = black
            }

            registerMatches(editor, entry)
            httpEditors[entry] = editor
            return editor
        }

        fun calculateWrappedHeight(text: String, font: Font, width: Int): Int {
            val frc = java.awt.font.FontRenderContext(null, true, true)
            val lineHeight = font.getLineMetrics("Ag", frc).height
            val usableWidth = width.coerceAtLeast(80).toFloat()
            var totalHeight = 0f

            text.split('\n').forEach { paragraph ->
                if (paragraph.isEmpty()) {
                    totalHeight += lineHeight
                } else {
                    val attributed = java.text.AttributedString(paragraph)
                    attributed.addAttribute(java.awt.font.TextAttribute.FONT, font)
                    val iterator = attributed.iterator
                    val measurer = java.awt.font.LineBreakMeasurer(
                        iterator, java.text.BreakIterator.getLineInstance(), frc
                    )

                    while (measurer.position < iterator.endIndex) {
                        val layout = measurer.nextLayout(usableWidth) ?: break
                        totalHeight += layout.ascent + layout.descent + layout.leading
                    }
                }
            }

            val safetySpace = lineHeight * 2f + 4f

            return kotlin.math.ceil((totalHeight + safetySpace).toDouble()).toInt().coerceAtLeast(
                kotlin.math.ceil(lineHeight.toDouble()).toInt() + safetySpace.toInt()
            )
        }

        fun createMessageRow(entry: LogEntry): JPanel {
            val row = JPanel(BorderLayout(10, 0)).apply {
                background = white
                isOpaque = true
                border = BorderFactory.createEmptyBorder(5, 8, 5, 8)
            }

            row.add(createLevelBadge(entry.level), BorderLayout.WEST)

            val message = LogPresentation.prepareMessage(entry.message)
            val colonIndex = message.indexOf(':')
            val key = if (colonIndex > 0) {
                message.substring(0, colonIndex).trim()
            } else {
                ""
            }
            val value = if (colonIndex > 0) {
                message.substring(colonIndex + 1).trim()
            } else {
                message
            }

            fun selectableText(
                text: String,
                color: Color,
                font: Font,
                fixedWidth: Int? = null,
                widthOffset: Int = 0
            ): JTextArea {
                return object : JTextArea(text) {
                    init {
                        foreground = color
                        background = white
                        this.font = font
                        isEditable = false
                        isFocusable = true
                        isOpaque = true
                        lineWrap = true
                        wrapStyleWord = true
                        border = BorderFactory.createEmptyBorder()
                        margin = Insets(0, 0, 0, 0)
                        cursor = java.awt.Cursor.getPredefinedCursor(
                            java.awt.Cursor.TEXT_CURSOR
                        )
                        registerMatches(this, entry)
                    }

                    override fun getPreferredSize(): Dimension {
                        val availableWidth =
                            fixedWidth ?: ((parent?.width ?: 700) - widthOffset).coerceAtLeast(120)

                        val textWidth =
                            (availableWidth - insets.left - insets.right).coerceAtLeast(80)

                        val textView = (ui as? javax.swing.plaf.TextUI)
                            ?.getRootView(this)

                        val calculatedHeight = if (textView != null) {
                            textView.setSize(textWidth.toFloat(), 0f)

                            kotlin.math.ceil(
                                textView.getPreferredSpan(javax.swing.text.View.Y_AXIS).toDouble()
                            ).toInt().coerceAtLeast(getFontMetrics(font).height) +
                                    insets.top + insets.bottom + 4
                        } else {
                            getFontMetrics(font).height * (lineCount + 2) +
                                    insets.top + insets.bottom
                        }

                        return Dimension(availableWidth, calculatedHeight)
                    }
                }.apply {
                    addComponentListener(object : java.awt.event.ComponentAdapter() {
                        override fun componentResized(e: java.awt.event.ComponentEvent) {
                            parent?.revalidate()
                            parent?.parent?.revalidate()
                        }
                    })
                }
            }

            val messageContent: JComponent =
                if (key.isNotEmpty() && key.length <= 70 && !key.contains("\n")) {
                    JPanel(BorderLayout(12, 0)).apply {
                        background = white
                        isOpaque = true

                        add(
                            selectableText(
                                key, secondary, Font("Dialog", Font.PLAIN, 13), fixedWidth = 190
                            ), BorderLayout.WEST
                        )

                        add(
                            selectableText(
                                value, black, Font("Dialog", Font.PLAIN, 13), widthOffset = 202
                            ), BorderLayout.CENTER
                        )
                    }
                } else {
                    selectableText(
                        message, black, Font("Dialog", Font.PLAIN, 13)
                    )
                }

            row.add(messageContent, BorderLayout.CENTER)
            return row
        }

        fun createNormalGroup(first: LogEntry): Pair<JPanel, JPanel> {
            val group = JPanel(BorderLayout(0, 5)).apply {
                background = white
                isOpaque = true
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderColor, 1, true),
                    BorderFactory.createEmptyBorder(7, 8, 7, 8)
                )
            }

            val groupHeader = JPanel(BorderLayout()).apply {
                background = white
                isOpaque = true

                add(
                    JLabel(first.tag).apply {
                        foreground = black
                        font = Font("Dialog", Font.BOLD, 14)
                    }, BorderLayout.WEST
                )

                add(
                    JLabel(first.app).apply {
                        foreground = secondary
                        font = Font("Dialog", Font.PLAIN, 12)
                    }, BorderLayout.EAST
                )
            }

            group.add(groupHeader, BorderLayout.NORTH)

            val messagesPanel = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                background = white
                isOpaque = true
            }

            messagesPanel.add(createMessageRow(first))
            group.add(messagesPanel, BorderLayout.CENTER)

            return group to messagesPanel
        }

        fun createHttpGroup(entry: LogEntry): JPanel {
            val group = JPanel(BorderLayout(0, 6)).apply {
                background = white
                isOpaque = true
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderColor, 1, true),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)
                )
            }

            val header = JPanel(BorderLayout()).apply {
                background = white
                isOpaque = true

                add(
                    JLabel("HTTP TRANSACTION").apply {
                        foreground = blue
                        font = Font("Dialog", Font.BOLD, 14)
                    }, BorderLayout.WEST
                )

                add(
                    JLabel(entry.app).apply {
                        foreground = secondary
                        font = Font("Dialog", Font.PLAIN, 12)
                    }, BorderLayout.EAST
                )
            }

            group.add(header, BorderLayout.NORTH)
            group.add(createHttpComponent(entry), BorderLayout.CENTER)

            return group
        }

        fun matchesFilters(entry: LogEntry): Boolean {
            if (selectedAppPackages.isNotEmpty() &&
                entry.app !in selectedAppPackages
            ) return false

            if (entry.tag != "HTTP") {
                val selectedLevels = levelFilters.filterValues { it.isSelected }.keys
                if (entry.level.isNotEmpty() && entry.level !in selectedLevels) {
                    return false
                }
            }

            if (hideNoiseCheckBox.isSelected && LogPresentation.isNoise(
                    entry.tag, entry.message
                )
            ) return false

            val query = searchField.text
            if (query.isNotBlank()) {
                val searchable = "${entry.app} ${entry.tag} ${entry.message}"
                if (findSearchRanges(searchable, query).isEmpty()) return false
            }

            return true
        }

        fun appendEntryToTimeline(entry: LogEntry) {
            if (!matchesFilters(entry)) {
                lastGroupKey = null
                lastMessagesPanel = null
                return
            }

            if (entry.tag == "HTTP") {
                timelinePanel.add(createHttpGroup(entry))
                timelinePanel.add(Box.createVerticalStrut(8))

                lastGroupKey = null
                lastMessagesPanel = null
                return
            }

            val groupKey = "${entry.app}::${entry.tag}"
            val currentMessagesPanel = lastMessagesPanel

            if (groupKey == lastGroupKey && currentMessagesPanel != null) {
                currentMessagesPanel.add(createMessageRow(entry))
            } else {
                val (group, messagesPanel) = createNormalGroup(entry)

                timelinePanel.add(group)
                timelinePanel.add(Box.createVerticalStrut(7))

                lastGroupKey = groupKey
                lastMessagesPanel = messagesPanel
            }
        }

        fun refreshTimeline() {
            rebuildTimer.stop()
            clearSearchMatches()

            if (!isRebuildingTimeline) {
                val scrollBar = timelineScroll.verticalScrollBar

                savedScrollValue = scrollBar.value
                wasAtBottomBeforeRebuild =
                    scrollBar.value + scrollBar.visibleAmount >= scrollBar.maximum - 40
            }

            isRebuildingTimeline = true

            rebuildEntries = entries.toList()
            rebuildIndex = 0

            httpEditors.clear()

            timelinePanel.removeAll()

            lastGroupKey = null
            lastMessagesPanel = null

            timelinePanel.revalidate()
            timelinePanel.repaint()

            rebuildTimer.start()
        }

        rebuildTimer = Timer(10) {
            var processed = 0
            val batchSize = 35

            while (processed < batchSize && rebuildIndex < rebuildEntries.size) {
                appendEntryToTimeline(rebuildEntries[rebuildIndex])
                rebuildIndex++
                processed++
            }

            if (rebuildIndex >= rebuildEntries.size) {
                val snapshotSize = rebuildEntries.size

                for (index in snapshotSize until entries.size) {
                    appendEntryToTimeline(entries[index])
                }

                rebuildTimer.stop()
                isRebuildingTimeline = false
                rebuildEntries = emptyList()

                timelinePanel.revalidate()
                timelinePanel.repaint()

                SwingUtilities.invokeLater {
                    val scrollBar = timelineScroll.verticalScrollBar

                    scrollBar.value = if (wasAtBottomBeforeRebuild) {
                        scrollBar.maximum
                    } else {
                        savedScrollValue.coerceIn(
                            scrollBar.minimum,
                            (scrollBar.maximum - scrollBar.visibleAmount).coerceAtLeast(
                                scrollBar.minimum
                            )
                        )
                    }

                    updateSearchResultLabel()

                    if (jumpToFirstMatch) {
                        jumpToFirstMatch = false
                        // Run after the new rows have been laid out.
                        SwingUtilities.invokeLater { navigateSearch(1) }
                    }
                }
            }
        }

        rebuildTimer.isRepeats = true

        val logUpdateTimer = Timer(50) {
            val scrollBar = timelineScroll.verticalScrollBar

            val wasAtBottom = scrollBar.value + scrollBar.visibleAmount >= scrollBar.maximum - 40

            var processed = 0
            val maxPerTick = 40

            val changedHttpEntries = java.util.Collections.newSetFromMap(
                IdentityHashMap<LogEntry, Boolean>()
            )

            while (processed < maxPerTick) {
                val parsed = pendingLogs.poll() ?: break

                val result = httpAggregator.consume(parsed)

                if (result.isNew) {
                    entries.add(result.entry)

                    if (!isRebuildingTimeline) {
                        appendEntryToTimeline(result.entry)
                    }
                } else if (result.entry.tag == "HTTP") {
                    changedHttpEntries.add(result.entry)
                }

                processed++
            }

            changedHttpEntries.forEach { entry ->
                httpEditors[entry]?.let { editor ->
                    clearSearchMatches(entry)
                    editor.highlighter.removeAllHighlights()
                    editor.text = renderHttpHtml(entry.message)
                    editor.caretPosition = 0
                    registerMatches(editor, entry)
                }
            }

            if (processed > 0) {
                updateSearchResultLabel()

                var trimmed = false

                if (entries.size > 5000) {
                    entries.subList(0, entries.size - 4000).clear()
                    trimmed = true
                }

                if (trimmed) {
                    refreshTimeline()
                } else if (!isRebuildingTimeline) {
                    timelinePanel.revalidate()
                    timelinePanel.repaint()
                }

                if (isCapturing && wasAtBottom) {
                    SwingUtilities.invokeLater {
                        scrollBar.value = scrollBar.maximum
                    }
                }
            }
        }

        logUpdateTimer.start()

        val logLineRegex = Regex(
            """^(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+)\s+(\d+)\s+(\d+)\s+([VDIWEAFS])\s+([^:]+):\s?(.*)$"""
        )

        fun parseLog(packageName: String, rawLine: String): LogEntry? {
            val match = logLineRegex.find(rawLine) ?: return null

            return LogEntry(
                time = match.groupValues[1],
                app = packageName,
                level = match.groupValues[4],
                tag = match.groupValues[5].trim(),
                message = match.groupValues[6],
                pid = match.groupValues[2],
                tid = match.groupValues[3]
            )
        }

        fun refreshApps() {
            val selectedDevice = deviceCombo.selectedItem as? AdbDevice

            if (selectedDevice == null) {
                statusLabel.text = "Select a device first"
                return
            }

            statusLabel.text = "Loading installed apps..."

            Thread {
                try {
                    val packages = AdbManager.getInstalledPackages(
                        adbPath, selectedDevice.serial
                    )

                    SwingUtilities.invokeLater {
                        allApps.clear()
                        allApps.addAll(packages)

                        selectedAppPackages.clear()
                        filterApps()
                        statusLabel.text = "${packages.size} apps loaded"
                    }
                } catch (exception: Exception) {
                    SwingUtilities.invokeLater {
                        statusLabel.text = "Apps error: ${exception.message}"
                    }
                }
            }.start()
        }

        fun refreshDevices() {
            statusLabel.text = "Searching for devices..."

            Thread {
                try {
                    val devices = AdbManager.getDevices(adbPath)

                    SwingUtilities.invokeLater {
                        deviceCombo.removeAllItems()
                        devices.forEach { deviceCombo.addItem(it) }

                        statusLabel.text = if (devices.isEmpty()) {
                            "No devices found"
                        } else {
                            "${devices.size} device(s) found"
                        }

                        if (devices.isNotEmpty()) {
                            deviceCombo.selectedIndex = 0
                            refreshApps()
                        }
                    }
                } catch (exception: Exception) {
                    SwingUtilities.invokeLater {
                        statusLabel.text = "Device error: ${exception.message}"
                    }
                }
            }.start()
        }

        refreshDevicesButton.addActionListener { refreshDevices() }
        loadAppsButton.addActionListener { refreshApps() }
        deviceCombo.addActionListener {
            if (deviceCombo.selectedItem != null) {
                refreshApps()
            }
        }
        startButton.addActionListener {
            if (isCapturing) {
                logcatManager.stop()
                isCapturing = false
                startButton.text = "Start"
                statusLabel.text = "Paused"
                return@addActionListener
            }

            val selectedDevice = deviceCombo.selectedItem as? AdbDevice

            if (selectedDevice == null) {
                statusLabel.text = "Select a device first"
                return@addActionListener
            }

            val selectedApps = selectedAppPackages.toList()

            if (selectedApps.isEmpty()) {
                statusLabel.text = "Select at least one app"
                return@addActionListener
            }

            isCapturing = true
            startButton.text = "Pause"
            statusLabel.text = "Starting Logcat..."

            logcatManager.start(
                adbPath = adbPath,
                deviceSerial = selectedDevice.serial,
                packages = selectedApps,
                onLog = { packageName, rawLine ->
                    val parsed = parseLog(packageName, rawLine)

                    if (parsed != null && !pendingLogs.offer(parsed)) {
                        pendingLogs.poll()
                        pendingLogs.offer(parsed)
                    }
                },
                onStatus = { message ->
                    SwingUtilities.invokeLater {
                        statusLabel.text = message
                    }
                },
                onError = { message ->
                    SwingUtilities.invokeLater {
                        statusLabel.text = "Error: $message"
                        isCapturing = false
                        startButton.text = "Start"
                        startButton.background = green
                    }
                })
        }

        clearButton.addActionListener {
            entries.clear()
            httpAggregator.clear()
            pendingLogs.clear()

            httpEditors.clear()

            rebuildTimer.stop()
            isRebuildingTimeline = false
            rebuildEntries = emptyList()
            rebuildIndex = 0

            lastGroupKey = null
            lastMessagesPanel = null

            refreshTimeline()
            statusLabel.text = "Logs cleared"
        }

        // Re-filter shortly after every edit; no Enter key is required.
        // A small debounce keeps typing responsive while avoiding a full rebuild per keystroke.
        val searchDebounceTimer = Timer(80) {
            jumpToFirstMatch = true
            refreshTimeline()
        }

        searchDebounceTimer.isRepeats = false

        searchField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) {
                searchDebounceTimer.restart()
            }

            override fun removeUpdate(e: DocumentEvent) {
                searchDebounceTimer.restart()
            }

            override fun changedUpdate(e: DocumentEvent) {
                searchDebounceTimer.restart()
            }
        })

        levelFilters.values.forEach { checkBox ->
            checkBox.addActionListener {
                refreshTimeline()
            }
        }

        hideNoiseCheckBox.addActionListener {
            refreshTimeline()
        }

        appList.addListSelectionListener {
            if (!it.valueIsAdjusting && !isUpdatingAppList) {
                selectedAppPackages.clear()
                selectedAppPackages.addAll(appList.selectedValuesList)
                refreshTimeline()
            }
        }
        appSearchField.document.addDocumentListener(
            object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent) = filterApps()
                override fun removeUpdate(e: DocumentEvent) = filterApps()
                override fun changedUpdate(e: DocumentEvent) = filterApps()
            }
        )

        val devicePanel = JPanel(FlowLayout(FlowLayout.LEFT, 8, 5)).apply {
            background = white

            add(JLabel("Device:").apply { foreground = black })
            add(deviceCombo)
            add(refreshDevicesButton)
        }

        val appPanel = JPanel(BorderLayout(0, 5)).apply {
            background = white
            border = BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(borderColor), "Applications"
            )
            add(appSearchField, BorderLayout.NORTH)
            add(appScroll, BorderLayout.CENTER)
        }

        val filterPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = white
        }

        val searchControlsPanel = JPanel(FlowLayout(FlowLayout.LEFT, 7, 3)).apply {
            background = white
            add(JLabel("Search:").apply { foreground = black })
            add(searchField)
            add(previousSearchButton)
            add(nextSearchButton)
            add(searchResultLabel)
        }

        val levelControlsPanel = JPanel(FlowLayout(FlowLayout.LEFT, 7, 3)).apply {
            background = white
            add(JLabel("Levels:").apply { foreground = black })
            levelFilters.values.forEach { add(it) }
            add(hideNoiseCheckBox)
        }

        filterPanel.add(searchControlsPanel)
        filterPanel.add(levelControlsPanel)

        val actionPanel = JPanel(FlowLayout(FlowLayout.LEFT, 8, 5)).apply {
            background = white
            add(startButton)
            add(clearButton)
            add(statusLabel)
        }

        val topPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = white

            add(devicePanel)
            add(filterPanel)
            add(actionPanel)
        }

        root.add(topPanel, BorderLayout.NORTH)
        root.add(appPanel, BorderLayout.WEST)
        root.add(timelineScroll, BorderLayout.CENTER)

        refreshDevices()

        val content = ContentFactory.getInstance().createContent(root, "", false)

        toolWindow.contentManager.addContent(content)
    }
}