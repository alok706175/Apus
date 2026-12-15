package com.apusapp.ppt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates valid OOXML (.pptx) presentations from a [PptPresentationModel].
 * Supports multiple slides, custom slide dimensions, solid/gradient backgrounds,
 * positioned text boxes, shapes, tables, and embedded images.
 */
object PptxWriter {

    suspend fun writePptx(model: PptPresentationModel, outputFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                outputFile.parentFile?.mkdirs()

                val slides = model.slides.ifEmpty { listOf(PptSlideModel(index = 0)) }
                val slideCx = (model.slideWidthPt * 12700f).toLong().coerceAtLeast(4572000L)
                val slideCy = (model.slideHeightPt * 12700f).toLong().coerceAtLeast(3429000L)

                data class MediaAsset(val fileName: String, val bytes: ByteArray, val ext: String)
                val mediaAssets = mutableListOf<MediaAsset>()
                val slideImageMap = HashMap<Int, List<Pair<String, String>>>() // slideIdx -> (rId, mediaFile)
                var mediaCounter = 1

                slides.forEachIndexed { sIdx, slide ->
                    val relsForSlide = mutableListOf<Pair<String, String>>()
                    if (slide.backgroundImageBytes != null) {
                        val name = "image${mediaCounter++}.jpg"
                        mediaAssets.add(MediaAsset(name, slide.backgroundImageBytes, "jpg"))
                        relsForSlide.add("rIdBg" to "../media/$name")
                    }
                    slide.elements.filterIsInstance<PptSlideElement.ImageElement>().forEachIndexed { iIdx, img ->
                        val ext = if (img.extension.equals("png", true)) "png" else "jpg"
                        val name = "image${mediaCounter++}.$ext"
                        mediaAssets.add(MediaAsset(name, img.imageBytes, ext))
                        relsForSlide.add("rIdImg${iIdx + 1}" to "../media/$name")
                    }
                    slideImageMap[sIdx] = relsForSlide
                }

                ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
                    zos.putNextEntry(ZipEntry("[Content_Types].xml"))
                    zos.write(buildContentTypes(slides.size, mediaAssets.map { it.ext }.distinct()).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("_rels/.rels"))
                    zos.write(ROOT_RELS.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/_rels/presentation.xml.rels"))
                    zos.write(buildPresentationRels(slides.size).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/presentation.xml"))
                    zos.write(buildPresentationXml(slides.size, slideCx, slideCy).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/slideMasters/slideMaster1.xml"))
                    zos.write(SLIDE_MASTER_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/slideMasters/_rels/slideMaster1.xml.rels"))
                    zos.write(SLIDE_MASTER_RELS.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/slideLayouts/slideLayout1.xml"))
                    zos.write(SLIDE_LAYOUT_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/slideLayouts/_rels/slideLayout1.xml.rels"))
                    zos.write(SLIDE_LAYOUT_RELS.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("ppt/theme/theme1.xml"))
                    zos.write(THEME_XML.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    mediaAssets.forEach { m ->
                        zos.putNextEntry(ZipEntry("ppt/media/${m.fileName}"))
                        zos.write(m.bytes)
                        zos.closeEntry()
                    }

                    slides.forEachIndexed { sIdx, slide ->
                        val sNum = sIdx + 1
                        val imgRels = slideImageMap[sIdx].orEmpty()
                        zos.putNextEntry(ZipEntry("ppt/slides/_rels/slide$sNum.xml.rels"))
                        zos.write(buildSlideRels(imgRels).toByteArray(Charsets.UTF_8))
                        zos.closeEntry()

                        zos.putNextEntry(ZipEntry("ppt/slides/slide$sNum.xml"))
                        zos.write(buildSlideXml(slide, slideCx, slideCy, imgRels).toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                }
                outputFile
            }
        }

    private fun buildContentTypes(slideCount: Int, exts: List<String>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        sb.append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-officedocument.relationships+xml"/>""")
        sb.append("""<Default Extension="xml" ContentType="application/xml"/>""")
        if (exts.contains("png")) sb.append("""<Default Extension="png" ContentType="image/png"/>""")
        if (exts.contains("jpg") || exts.contains("jpeg")) {
            sb.append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
            sb.append("""<Default Extension="jpeg" ContentType="image/jpeg"/>""")
        }
        sb.append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        sb.append("""<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
        sb.append("""<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
        sb.append("""<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""")
        for (i in 1..slideCount) {
            sb.append("""<Override PartName="/ppt/slides/slide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
        }
        sb.append("""</Types>""")
        return sb.toString()
    }

    private fun buildPresentationRels(slideCount: Int): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        sb.append("""<Relationship Id="rIdMaster" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
        sb.append("""<Relationship Id="rIdTheme" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>""")
        for (i in 1..slideCount) {
            sb.append("""<Relationship Id="rIdSlide$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$i.xml"/>""")
        }
        sb.append("""</Relationships>""")
        return sb.toString()
    }

    private fun buildPresentationXml(slideCount: Int, cx: Long, cy: Long): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sb.append("""<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rIdMaster"/></p:sldMasterIdLst>""")
        sb.append("""<p:sldIdLst>""")
        for (i in 1..slideCount) {
            sb.append("""<p:sldId id="${255 + i}" r:id="rIdSlide$i"/>""")
        }
        sb.append("""</p:sldIdLst>""")
        sb.append("""<p:sldSz cx="$cx" cy="$cy"/><p:notesSz cx="$cy" cy="$cx"/>""")
        sb.append("""</p:presentation>""")
        return sb.toString()
    }

    private fun buildSlideRels(imgRels: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        sb.append("""<Relationship Id="rIdLayout" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>""")
        imgRels.forEach { (rId, target) ->
            sb.append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="$target"/>""")
        }
        sb.append("""</Relationships>""")
        return sb.toString()
    }

    private fun buildSlideXml(
        slide: PptSlideModel,
        slideCx: Long,
        slideCy: Long,
        imgRels: List<Pair<String, String>>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sb.append("<p:cSld>")

        // Background
        sb.append("<p:bg><p:bgPr>")
        if (slide.backgroundImageBytes != null && imgRels.any { it.first == "rIdBg" }) {
            sb.append("""<a:blipFill><a:blip r:embed="rIdBg"/><a:stretch><a:fillRect/></a:stretch></a:blipFill>""")
        } else {
            val hex = String.format("%06X", slide.backgroundColorArgb and 0xFFFFFFL)
            sb.append("""<a:solidFill><a:srgbClr val="$hex"/></a:solidFill>""")
        }
        sb.append("<a:effectLst/></p:bgPr></p:bg>")

        sb.append("<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>")

        var spId = 2
        var imgIdx = 1

        slide.elements.forEach { el ->
            val x = (el.normLeft * slideCx).toLong().coerceAtLeast(0L)
            val y = (el.normTop * slideCy).toLong().coerceAtLeast(0L)
            val w = ((el.normRight - el.normLeft) * slideCx).toLong().coerceAtLeast(127000L)
            val h = ((el.normBottom - el.normTop) * slideCy).toLong().coerceAtLeast(127000L)

            when (el) {
                is PptSlideElement.TextBox -> {
                    val id = spId++
                    sb.append("""<p:sp><p:nvSpPr><p:cNvPr id="$id" name="TextBox $id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>""")
                    sb.append("""<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom>""")
                    if (el.fillColorArgb != null) {
                        val fHex = String.format("%06X", el.fillColorArgb and 0xFFFFFFL)
                        sb.append("""<a:solidFill><a:srgbClr val="$fHex"/></a:solidFill>""")
                    } else {
                        sb.append("<a:noFill/>")
                    }
                    sb.append("</p:spPr><p:txBody><a:bodyPr wrap=\"square\"/><a:lstStyle/>")
                    el.paragraphs.forEach { p ->
                        val algn = when (p.alignment) {
                            PptAlignment.CENTER -> "ctr"
                            PptAlignment.RIGHT -> "r"
                            PptAlignment.LEFT -> "l"
                        }
                        sb.append("""<a:p><a:pPr algn="$algn">""")
                        if (p.isBullet) sb.append("""<a:buChar char="•"/>""")
                        else if (p.isNumbered) sb.append("""<a:buAutoNum type="arabicPeriod"/>""")
                        sb.append("</a:pPr>")
                        p.runs.forEach { r ->
                            val sz = (r.fontSizeSp * 100f).toInt().coerceIn(800, 5400)
                            val bAttr = if (r.isBold) """ b="1"""" else ""
                            val iAttr = if (r.isItalic) """ i="1"""" else ""
                            val cHex = String.format("%06X", r.colorArgb and 0xFFFFFFL)
                            sb.append("""<a:r><a:rPr sz="$sz"$bAttr$iAttr><a:solidFill><a:srgbClr val="$cHex"/></a:solidFill></a:rPr><a:t>${escapeXml(r.text)}</a:t></a:r>""")
                        }
                        sb.append("</a:p>")
                    }
                    sb.append("</p:txBody></p:sp>")
                }

                is PptSlideElement.ShapeElement -> {
                    val id = spId++
                    val prst = when (el.shapeType) {
                        PptShapeType.ROUNDED_RECT -> "roundRect"
                        PptShapeType.OVAL -> "ellipse"
                        PptShapeType.LINE -> "line"
                        else -> "rect"
                    }
                    sb.append("""<p:sp><p:nvSpPr><p:cNvPr id="$id" name="Shape $id"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>""")
                    sb.append("""<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="$prst"><a:avLst/></a:prstGeom>""")
                    val fHex = String.format("%06X", (el.fillColorArgb ?: 0xFFE2E8F0L) and 0xFFFFFFL)
                    sb.append("""<a:solidFill><a:srgbClr val="$fHex"/></a:solidFill></p:spPr></p:sp>""")
                }

                is PptSlideElement.ImageElement -> {
                    val id = spId++
                    val rId = "rIdImg${imgIdx++}"
                    sb.append("""<p:pic><p:nvPicPr><p:cNvPr id="$id" name="Picture $id"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>""")
                    sb.append("""<p:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>""")
                    sb.append("""<p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>""")
                }

                is PptSlideElement.TableElement -> {
                    val id = spId++
                    val cols = el.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                    val colW = w / cols
                    val rowH = h / el.rows.size.coerceAtLeast(1)
                    sb.append("""<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="$id" name="Table $id"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>""")
                    sb.append("""<p:xfrm><a:off x="$x" y="$y"/><a:ext cx="$w" cy="$h"/></p:xfrm>""")
                    sb.append("""<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr/><a:tblGrid>""")
                    repeat(cols) { sb.append("""<a:gridCol w="$colW"/>""") }
                    sb.append("</a:tblGrid>")
                    el.rows.forEach { row ->
                        sb.append("""<a:tr h="$rowH">""")
                        for (c in 0 until cols) {
                            val txt = row.getOrNull(c).orEmpty()
                            sb.append("""<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr sz="1200"/><a:t>${escapeXml(txt)}</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>""")
                        }
                        sb.append("</a:tr>")
                    }
                    sb.append("</a:tbl></a:graphicData></a:graphic></p:graphicFrame>")
                }

                else -> Unit
            }
        }

        sb.append("</p:spTree></p:cSld></p:sld>")
        return sb.toString()
    }

    private fun escapeXml(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code == 0x9 || ch.code == 0xA || ch.code == 0xD || ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>""" +
            """</Relationships>"""

    private const val SLIDE_MASTER_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<p:sldMaster xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
            """<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>""" +
            """<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>""" +
            """<p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rIdLayout1"/></p:sldLayoutIdLst></p:sldMaster>"""

    private const val SLIDE_MASTER_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rIdLayout1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>""" +
            """<Relationship Id="rIdTheme1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>""" +
            """</Relationships>"""

    private const val SLIDE_LAYOUT_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<p:sldLayout xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" type="blank">""" +
            """<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld></p:sldLayout>"""

    private const val SLIDE_LAYOUT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rIdMaster1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>""" +
            """</Relationships>"""

    private const val THEME_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="ApusTheme">""" +
            """<a:themeElements><a:clrScheme name="Office"><a:dk1><a:sysClr val="windowText" lastClr="000000"/></a:dk1><a:lt1><a:sysClr val="window" lastClr="FFFFFF"/></a:lt1><a:dk2><a:srgbClr val="1F2937"/></a:dk2><a:lt2><a:srgbClr val="F3F4F6"/></a:lt2><a:accent1><a:srgbClr val="2563EB"/></a:accent1><a:accent2><a:srgbClr val="EA580C"/></a:accent2><a:accent3><a:srgbClr val="16A34A"/></a:accent3><a:accent4><a:srgbClr val="9333EA"/></a:accent4><a:accent5><a:srgbClr val="0891B2"/></a:accent5><a:accent6><a:srgbClr val="D97706"/></a:accent6><a:hlink><a:srgbClr val="2563EB"/></a:hlink><a:folHlink><a:srgbClr val="7C3AED"/></a:folHlink></a:clrScheme>""" +
            """<a:fontScheme name="Office"><a:majorFont><a:latin typeface="Calibri"/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/></a:minorFont></a:fontScheme>""" +
            """<a:fmtScheme name="Office"><a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst><a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme>""" +
            """</a:themeElements></a:theme>"""
}
