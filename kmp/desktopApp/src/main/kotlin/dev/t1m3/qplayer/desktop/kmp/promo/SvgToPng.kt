package dev.t1m3.qplayer.desktop.kmp.promo

import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import org.jetbrains.skia.svg.SVGLength
import java.io.File

/** Rasterizes an SVG to a square transparent PNG. Args: in.svg out.png size */
fun main(args: Array<String>) {
    val size = args[2].toInt()
    val dom = SVGDOM(Data.makeFromBytes(File(args[0]).readBytes()))
    dom.root!!.width = SVGLength(size.toFloat())
    dom.root!!.height = SVGLength(size.toFloat())
    val surface = Surface.makeRasterN32Premul(size, size)
    dom.setContainerSize(size.toFloat(), size.toFloat())
    dom.render(surface.canvas)
    val png = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!
    File(args[1]).writeBytes(png.bytes)
}
