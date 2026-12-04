package com.expressive.files.platform

data class OcrLineBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class OcrPageResult(
    val fullText: String,
    val lines: List<OcrLineBox>
)
