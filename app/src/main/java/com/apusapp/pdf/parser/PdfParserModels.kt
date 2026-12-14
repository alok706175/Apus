package com.apusapp.pdf.parser

import android.graphics.RectF

data class PdfBoxDimensions(
    val mediaBox: RectF,
    val cropBox: RectF?,
    val bleedBox: RectF?,
    val trimBox: RectF?,
    val artBox: RectF?,
    val widthPoints: Float,
    val heightPoints: Float,
    val widthMm: Float,
    val heightMm: Float,
    val rotationDegrees: Int,
)

data class PdfFontInfo(
    val name: String,
    val type: String,
    val encoding: String,
    val isEmbedded: Boolean,
    val isSubset: Boolean,
    val hasToUnicodeCMap: Boolean,
    val isBold: Boolean,
    val isItalic: Boolean,
)

data class PdfImageInfo(
    val name: String,
    val pageIndex: Int,
    val width: Int,
    val height: Int,
    val colorSpace: String,
    val bitsPerComponent: Int,
    val compressionFilter: String,
    val hasSoftMask: Boolean,
)

data class PdfGraphicsSummary(
    val pageIndex: Int,
    val lineOrPathCount: Int,
    val rectCount: Int,
    val curveCount: Int,
    val fillOpCount: Int,
    val strokeOpCount: Int,
    val clipOpCount: Int,
    val transformCount: Int,
)

data class PdfPositionedRun(
    val text: String,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val fontSizePt: Float,
    val fontName: String,
    val isBold: Boolean,
    val isItalic: Boolean,
)

enum class LayoutBlockType {
    HEADING,
    PARAGRAPH,
    LIST_ITEM,
    TABLE_ROW,
    HEADER_OR_FOOTER,
}

data class PdfLayoutBlock(
    val type: LayoutBlockType,
    val text: String,
    val columnIndex: Int,
    val bounds: RectF,
)

data class PdfLinkInfo(
    val pageIndex: Int,
    val isExternal: Boolean,
    val target: String,
)

data class PdfStructureSummary(
    val headerVersion: String,
    val hasXrefOrTrailer: Boolean,
    val pageCount: Int,
    val outlineCount: Int,
    val annotationCount: Int,
    val formFieldCount: Int,
    val signatureCount: Int,
    val embeddedFileNames: List<String>,
    val links: List<PdfLinkInfo>,
    val isEncrypted: Boolean,
)

data class PdfDocumentMetadataInfo(
    val title: String,
    val author: String,
    val subject: String,
    val keywords: String,
    val creator: String,
    val producer: String,
    val creationDate: String,
    val modificationDate: String,
    val pdfVersion: String,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val isEncrypted: Boolean,
    val language: String,
    val hasXmpMetadata: Boolean,
)

data class PdfPageAnalysis(
    val pageIndex: Int,
    val dimensions: PdfBoxDimensions,
    val isScannedOrImageOnly: Boolean,
    val extractedText: String,
    val usedOcr: Boolean,
    val layoutBlocks: List<PdfLayoutBlock>,
    val fonts: List<PdfFontInfo>,
    val images: List<PdfImageInfo>,
    val graphics: PdfGraphicsSummary,
)
