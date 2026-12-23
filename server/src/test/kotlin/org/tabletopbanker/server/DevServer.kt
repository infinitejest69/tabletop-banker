package org.tabletopbanker.server

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import java.io.File

fun main(args: Array<String>): Unit = runBlocking {
    val root = File(args.first())
    val port = GameHost { path -> File(root, path).takeIf { it.isFile }?.readBytes() }.start()
    println("Open http://localhost:$port on this computer, or http://${LocalAddress.find()}:$port on a phone.")
    awaitCancellation()
}
