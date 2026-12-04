package io.github.mangi.eta.ui.markdown.rich

import io.github.mangi.eta.ui.markdown.MarkdownImageGrid
import io.github.mangi.eta.ui.markdown.MarkdownParagraph
import io.github.mangi.eta.ui.markdown.StreamingGfmParserSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RichBlockParserTest {

    @Test
    fun parseMermaidDetectsDiagramKindsAndTitle() {
        val flow = RichBlockParser.parseMermaid(
            """
            %% title: Login Flow
            flowchart TD
                A[Start] --> B[End]
            """.trimIndent(),
        )
        assertEquals(MermaidDiagramKind.Flowchart, flow.kind)
        assertEquals("Login Flow", flow.title)
        assertEquals(1, flow.nodeCountHint)

        assertEquals(
            MermaidDiagramKind.Sequence,
            RichBlockParser.parseMermaid("sequenceDiagram\nA->>B: Hi").kind,
        )
        assertEquals(
            MermaidDiagramKind.ClassDiagram,
            RichBlockParser.parseMermaid("classDiagram\nclass Foo").kind,
        )
        assertEquals(
            MermaidDiagramKind.StateDiagram,
            RichBlockParser.parseMermaid("stateDiagram-v2\n[*] --> Idle").kind,
        )
        assertEquals(
            MermaidDiagramKind.ErDiagram,
            RichBlockParser.parseMermaid("erDiagram\nUSER ||--o{ ORDER : places").kind,
        )
        assertEquals(
            MermaidDiagramKind.Gantt,
            RichBlockParser.parseMermaid("gantt\ntitle Roadmap\nTask1 :a1, 2026-01-01, 5d").kind,
        )
        assertEquals(
            MermaidDiagramKind.Pie,
            RichBlockParser.parseMermaid("pie\n\"A\" : 60\n\"B\" : 40").kind,
        )
        assertEquals(
            MermaidDiagramKind.Mindmap,
            RichBlockParser.parseMermaid("mindmap\nroot((Eta))").kind,
        )
    }

    @Test
    fun parseChartSupportsBarLineDonutAndFillsDefaultLabels() {
        val bar = RichBlockParser.parseChart(
            """
            {
              "type": "bar",
              "title": "Latency",
              "unit": "ms",
              "series": [{"name": "P50", "values": [12, 18, 15]}]
            }
            """.trimIndent(),
        )
        assertNotNull(bar)
        assertEquals(ChartKind.Bar, bar!!.kind)
        assertEquals(listOf("1", "2", "3"), bar.labels)
        assertEquals("ms", bar.unit)

        val line = RichBlockParser.parseChart(
            """
            {
              "type": "line",
              "labels": ["Mon", "Tue"],
              "series": [{"name": "DAU", "values": [100, 140]}]
            }
            """.trimIndent(),
        )
        assertNotNull(line)
        assertEquals(ChartKind.Line, line!!.kind)

        val donut = RichBlockParser.parseChart(
            """
            {
              "type": "pie",
              "slices": [
                {"label": "Android", "value": 70},
                {"label": "Bad", "value": -5},
                {"label": "iOS", "value": 30}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(donut)
        assertEquals(ChartKind.Donut, donut!!.kind)
        assertEquals(2, donut.slices.size)
    }

    @Test
    fun parseChartRejectsMalformedOrEmptyPayloads() {
        assertNull(RichBlockParser.parseChart("{broken json"))
        assertNull(RichBlockParser.parseChart("""{"type":"bar","series":[]}"""))
        assertNull(RichBlockParser.parseChart("""{"type":"donut","slices":[]}"""))
    }

    @Test
    fun parseImageGridCapsAtFourAndFiltersEmptyUrls() {
        val grid = RichBlockParser.parseImageGrid(
            """
            {
              "title": "Gallery",
              "items": [
                {"url": "   "},
                {"url": "https://example.com/1.png", "caption": "First"},
                {"url": "https://example.com/2.png"},
                {"url": "https://example.com/3.png"},
                {"url": "https://example.com/4.png"},
                {"url": "https://example.com/5.png"}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(grid)
        assertEquals("Gallery", grid!!.title)
        assertEquals(4, grid.items.size)
        assertEquals("https://example.com/1.png", grid.items.first().url)
        assertEquals("First", grid.items.first().caption)

        assertNull(RichBlockParser.parseImageGrid("not json"))
        assertNull(RichBlockParser.parseImageGrid("""{"items":[{"url":""}]}"""))
    }

    @Test
    fun parseTaskStatusMapsStatesAndClampsProgress() {
        val task = RichBlockParser.parseTaskStatus(
            """
            {
              "title": "Build Pipeline",
              "status": "in_progress",
              "progress": 150,
              "steps": [
                {"title": "Clone", "state": "done"},
                {"title": "Compile", "state": "active"},
                {"title": "Sign", "state": "error"}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(task)
        assertEquals(TaskStepState.Running, task!!.status)
        assertEquals(1.0f, task.progress!!, 0.0001f)
        assertEquals(TaskStepState.Completed, task.steps[0].state)
        assertEquals(TaskStepState.Running, task.steps[1].state)
        assertEquals(TaskStepState.Failed, task.steps[2].state)

        assertNull(RichBlockParser.parseTaskStatus("""{"title": "   "}"""))
        assertNull(RichBlockParser.parseTaskStatus("{invalid"))
    }

    @Test
    fun parseChartAcceptsDataAndNameAliases() {
        val bar = RichBlockParser.parseChart(
            """
            {
              "type": "bar",
              "title": "月度销售额",
              "labels": ["1月", "2月"],
              "series": [{"name": "销售额", "data": [120, 138], "color": "#2563EB"}]
            }
            """.trimIndent(),
        )
        assertNotNull(bar)
        assertEquals(ChartKind.Bar, bar!!.kind)
        assertEquals(listOf(120f, 138f), bar.series.single().values)
        assertEquals("#2563EB", bar.series.single().colorHex)

        val donut = RichBlockParser.parseChart(
            """
            {
              "type": "donut",
              "data": [
                {"name": "直接访问", "value": 42, "color": "#2563EB"},
                {"name": "搜索引擎", "value": 28}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(donut)
        assertEquals(ChartKind.Donut, donut!!.kind)
        assertEquals(listOf("直接访问", "搜索引擎"), donut.slices.map { it.label })
        assertEquals("#2563EB", donut.slices.first().colorHex)
    }

    @Test
    fun parseTaskStatusAcceptsStatusAliasAndPercentProgress() {
        val task = RichBlockParser.parseTaskStatus(
            """
            {
              "title": "季度市场调研报告",
              "status": "in_progress",
              "progress": 65,
              "steps": [
                {"name": "收集问卷数据", "status": "completed", "description": "已全部入库"},
                {"label": "清洗并去重", "status": "running"},
                {"title": "校验历史数据", "status": "failed"}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(task)
        assertEquals(0.65f, task!!.progress!!, 0.0001f)
        assertEquals(TaskStepState.Completed, task.steps[0].state)
        assertEquals("已全部入库", task.steps[0].detail)
        assertEquals(TaskStepState.Running, task.steps[1].state)
        assertEquals(TaskStepState.Failed, task.steps[2].state)
    }

    @Test
    fun parseImageGridAcceptsSrcPathAndAltAliases() {
        val grid = RichBlockParser.parseImageGrid(
            """
            {
              "items": [
                {"src": "https://example.com/a.jpg", "alt": "远程图"},
                {"path": "/sdcard/Pictures/b.png", "title": "本地图"}
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(grid)
        assertEquals(2, grid!!.items.size)
        assertEquals("https://example.com/a.jpg", grid.items[0].url)
        assertEquals("远程图", grid.items[0].caption)
        assertEquals("/sdcard/Pictures/b.png", grid.items[1].url)
        assertEquals("本地图", grid.items[1].caption)
    }

    @Test
    fun markdownStandaloneImageParagraphConvertsToImageGridOnlyWhenClean() {
        val parser = StreamingGfmParserSession()

        val standaloneSource = "![地球](https://example.com/earth.jpg)\n\n![本地图](/sdcard/a.png)"
        val standaloneDoc = parser.parse(standaloneSource, isComplete = true).document
        assertEquals(2, standaloneDoc.blocks.size)
        val firstGrid = standaloneDoc.blocks[0] as MarkdownImageGrid
        assertEquals("https://example.com/earth.jpg", firstGrid.spec.items.single().url)
        assertEquals("地球", firstGrid.spec.items.single().caption)
        val secondGrid = standaloneDoc.blocks[1] as MarkdownImageGrid
        assertEquals("/sdcard/a.png", secondGrid.spec.items.single().url)

        val inlineMixedSource = "请看这张图 ![配图](https://example.com/a.jpg) 的细节"
        val inlineMixedDoc = parser.parse(inlineMixedSource, isComplete = true).document
        assertTrue(inlineMixedDoc.blocks.single() is MarkdownParagraph)

        val streamingPartial = "![尚未闭合](https://example.com/a.jpg"
        val streamingDoc = parser.parse(streamingPartial, isComplete = false).document
        assertTrue(streamingDoc.blocks.all { it !is MarkdownImageGrid })
    }

    @Test
    fun parseImageGridAcceptsTopLevelJsonArray() {
        val grid = RichBlockParser.parseImageGrid(
            """
            [
              { "src": "https://picsum.photos/id/1015/800/500", "alt": "山谷河流" },
              { "src": "https://example.invalid/broken.jpg", "alt": "坏图测试" }
            ]
            """.trimIndent(),
        )
        assertNotNull(grid)
        assertNull(grid!!.title)
        assertEquals(2, grid.items.size)
        assertEquals("https://picsum.photos/id/1015/800/500", grid.items[0].url)
        assertEquals("山谷河流", grid.items[0].caption)
        assertEquals("https://example.invalid/broken.jpg", grid.items[1].url)
    }

    @Test
    fun parseChartDonutAcceptsSeriesWithScalarData() {
        val donut = RichBlockParser.parseChart(
            """
            {
              "type": "donut",
              "title": "流量来源占比",
              "unit": "%",
              "series": [
                { "name": "自然搜索", "data": 40 },
                { "name": "社交分享", "data": 25 },
                { "name": "直接访问", "data": 20 },
                { "name": "付费广告", "data": 15 }
              ]
            }
            """.trimIndent(),
        )
        assertNotNull(donut)
        assertEquals(ChartKind.Donut, donut!!.kind)
        assertEquals("%", donut.unit)
        assertEquals(4, donut.slices.size)
        assertEquals(listOf("自然搜索", "社交分享", "直接访问", "付费广告"), donut.slices.map { it.label })
        assertEquals(listOf(40f, 25f, 20f, 15f), donut.slices.map { it.value })
    }
}
