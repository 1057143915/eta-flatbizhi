package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
              "progress": 1.8,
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
}
