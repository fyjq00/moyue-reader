package com.moyue.reader.core.comic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderImportPlannerTest {

    private fun img(name: String, size: Long = 100L) =
        ScannedFile(name = name, uri = "content://doc/$name", sizeBytes = size)

    private fun file(name: String, size: Long = 200L) =
        ScannedFile(name = name, uri = "content://doc/$name", sizeBytes = size)

    @Test
    fun `flat image folder becomes single comic without wrapper collection`() {
        val root = ScannedDirectory(
            name = "进击的巨人 第01话",
            files = listOf(img("10.jpg"), img("2.jpg"), img("1.jpg"), file("readme.txt")),
        )

        val plan = FolderImportPlanner.planComicFolder(root)
        assertTrue(plan is ImportPlanNode.ImageComicNode)
        val comic = plan as ImportPlanNode.ImageComicNode
        assertEquals("进击的巨人 第01话", comic.title)
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg"), comic.images.map { it.name })
        assertEquals(1, FolderImportPlanner.countBooks(plan))
        assertEquals(0, FolderImportPlanner.countCollections(plan))
    }

    @Test
    fun `big folder containing small image folders creates collection with leaf folders as comics`() {
        val root = ScannedDirectory(
            name = "进击的巨人",
            subdirectories = listOf(
                ScannedDirectory("第10话", files = listOf(img("01.jpg"), img("02.jpg"))),
                ScannedDirectory("第2话", files = listOf(img("01.jpg"))),
                ScannedDirectory("第1话", files = listOf(img("02.jpg"), img("01.jpg"))),
            ),
        )

        val plan = FolderImportPlanner.planComicFolder(root) as ImportPlanNode.CollectionNode
        assertEquals("进击的巨人", plan.name)
        assertEquals(3, plan.children.size)
        assertEquals(
            listOf("第1话", "第2话", "第10话"),
            plan.children.map { (it as ImportPlanNode.ImageComicNode).title },
        )
        assertEquals(
            listOf("01.jpg", "02.jpg"),
            (plan.children[0] as ImportPlanNode.ImageComicNode).images.map { it.name },
        )
        assertEquals(3, FolderImportPlanner.countBooks(plan))
        assertEquals(1, FolderImportPlanner.countCollections(plan))
    }

    @Test
    fun `multi-level nested folders create multi-level collections with smallest folder as comic`() {
        val root = ScannedDirectory(
            name = "漫画总库",
            subdirectories = listOf(
                ScannedDirectory(
                    name = "日漫",
                    subdirectories = listOf(
                        ScannedDirectory(
                            name = "海贼王",
                            subdirectories = listOf(
                                ScannedDirectory(
                                    name = "第一卷",
                                    subdirectories = listOf(
                                        ScannedDirectory("第1话", files = listOf(img("01.png"))),
                                        ScannedDirectory("第2话", files = listOf(img("01.png"))),
                                    ),
                                ),
                                ScannedDirectory(
                                    name = "第二卷",
                                    subdirectories = listOf(
                                        ScannedDirectory("第3话", files = listOf(img("01.png"))),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
                ScannedDirectory(
                    name = "国漫",
                    subdirectories = listOf(
                        ScannedDirectory("一人之下 第1话", files = listOf(img("a.webp"), img("b.webp"))),
                    ),
                ),
            ),
        )

        val plan = FolderImportPlanner.planComicFolder(root) as ImportPlanNode.CollectionNode
        assertEquals("漫画总库", plan.name)
        assertEquals(4, FolderImportPlanner.countBooks(plan))
        // 漫画总库, 国漫, 日漫, 海贼王, 第一卷, 第二卷 => 6 collections
        assertEquals(6, FolderImportPlanner.countCollections(plan))

        val guoman = plan.children.first { (it as ImportPlanNode.CollectionNode).name == "国漫" }
            as ImportPlanNode.CollectionNode
        assertEquals(1, guoman.children.size)
        assertEquals("一人之下 第1话", (guoman.children[0] as ImportPlanNode.ImageComicNode).title)

        val riman = plan.children.first { (it as ImportPlanNode.CollectionNode).name == "日漫" }
            as ImportPlanNode.CollectionNode
        val onePiece = riman.children.single() as ImportPlanNode.CollectionNode
        assertEquals("海贼王", onePiece.name)
        assertEquals(2, onePiece.children.size)
        val vol1 = onePiece.children[0] as ImportPlanNode.CollectionNode
        assertEquals("第一卷", vol1.name)
        assertEquals(listOf("第1话", "第2话"), vol1.children.map { (it as ImportPlanNode.ImageComicNode).title })
    }

    @Test
    fun `mixed folder with direct images and subfolders preserves all images`() {
        val root = ScannedDirectory(
            name = "画集系列",
            files = listOf(img("cover2.jpg"), img("cover1.jpg")),
            subdirectories = listOf(
                ScannedDirectory("正篇", files = listOf(img("01.jpg"))),
                ScannedDirectory("番外", files = listOf(img("01.jpg"))),
            ),
        )

        val plan = FolderImportPlanner.planComicFolder(root) as ImportPlanNode.CollectionNode
        assertEquals("画集系列", plan.name)
        assertEquals(3, plan.children.size)
        val directComic = plan.children[0] as ImportPlanNode.ImageComicNode
        assertEquals("画集系列", directComic.title)
        assertEquals(listOf("cover1.jpg", "cover2.jpg"), directComic.images.map { it.name })
        assertEquals(3, FolderImportPlanner.countBooks(plan))
        assertEquals(1, FolderImportPlanner.countCollections(plan))
    }

    @Test
    fun `empty and hidden folders are pruned cleanly`() {
        val root = ScannedDirectory(
            name = "下载目录",
            files = listOf(file(".nomedia"), file("Thumbs.db"), file("notes.txt")),
            subdirectories = listOf(
                ScannedDirectory("空文件夹"),
                ScannedDirectory(".hidden", files = listOf(img("01.jpg"))),
                ScannedDirectory("__MACOSX", files = listOf(img("._01.jpg"))),
                ScannedDirectory(
                    name = "有效漫画",
                    subdirectories = listOf(
                        ScannedDirectory("空子目录"),
                        ScannedDirectory("第1话", files = listOf(img("01.jpg"))),
                    ),
                ),
            ),
        )

        val plan = FolderImportPlanner.planComicFolder(root) as ImportPlanNode.CollectionNode
        assertEquals("下载目录", plan.name)
        assertEquals(1, plan.children.size)
        val validCol = plan.children.single() as ImportPlanNode.CollectionNode
        assertEquals("有效漫画", validCol.name)
        assertEquals(1, validCol.children.size)
        assertEquals("第1话", (validCol.children.single() as ImportPlanNode.ImageComicNode).title)

        val emptyRoot = ScannedDirectory(
            name = "全空目录",
            files = listOf(file("readme.txt")),
            subdirectories = listOf(ScannedDirectory("子空目录")),
        )
        assertNull(FolderImportPlanner.planComicFolder(emptyRoot))
    }

    @Test
    fun `comic folder planner supports mixed comic archives and image folders`() {
        val root = ScannedDirectory(
            name = "混合漫画包",
            files = listOf(file("vol2.cbz"), file("vol1.cbz"), file("manga.epub")),
            subdirectories = listOf(
                ScannedDirectory("番外散图", files = listOf(img("01.jpg"))),
            ),
        )

        val plan = FolderImportPlanner.planComicFolder(
            root = root,
            isExtraComicArchive = { it.name.endsWith(".epub") },
        ) as ImportPlanNode.CollectionNode

        assertEquals(4, FolderImportPlanner.countBooks(plan))
        assertEquals(1, FolderImportPlanner.countCollections(plan))
        assertTrue(plan.children[0] is ImportPlanNode.FileBookNode)
        assertEquals("manga.epub", (plan.children[0] as ImportPlanNode.FileBookNode).file.name)
        assertEquals("vol1.cbz", (plan.children[1] as ImportPlanNode.FileBookNode).file.name)
        assertEquals("vol2.cbz", (plan.children[2] as ImportPlanNode.FileBookNode).file.name)
        assertEquals("番外散图", (plan.children[3] as ImportPlanNode.ImageComicNode).title)
    }

    @Test
    fun `novel folder planner handles single file and multi-level novel folders`() {
        val singleRoot = ScannedDirectory(
            name = "单本目录",
            files = listOf(file("三体.txt")),
        )
        val singlePlan = FolderImportPlanner.planNovelFolder(singleRoot)
        assertTrue(singlePlan is ImportPlanNode.FileBookNode)
        assertEquals("三体.txt", (singlePlan as ImportPlanNode.FileBookNode).file.name)

        val nestedRoot = ScannedDirectory(
            name = "小说书库",
            subdirectories = listOf(
                ScannedDirectory(
                    name = "金庸",
                    files = listOf(file("天龙八部.txt"), file("笑傲江湖.epub")),
                ),
                ScannedDirectory("空目录"),
            ),
        )
        val nestedPlan = FolderImportPlanner.planNovelFolder(nestedRoot) as ImportPlanNode.CollectionNode
        assertEquals("小说书库", nestedPlan.name)
        assertEquals(2, FolderImportPlanner.countBooks(nestedPlan))
        assertEquals(2, FolderImportPlanner.countCollections(nestedPlan))
        val jinyong = nestedPlan.children.single() as ImportPlanNode.CollectionNode
        assertEquals("金庸", jinyong.name)
        assertEquals(2, jinyong.children.size)
    }
}
