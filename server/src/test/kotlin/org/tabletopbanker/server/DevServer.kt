package org.tabletopbanker.server

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.tabletopbanker.engine.Board
import java.io.File
import java.util.UUID

fun main(args: Array<String>): Unit = runBlocking {
    val root = File(args.first())
    val secret = UUID.randomUUID().toString()
    val port = GameHost(Table(Board.bundled(), secret)) { path -> File(root, path).takeIf { it.isFile }?.readBytes() }.start()
    println("Host:  http://localhost:$port/#host=$secret")
    println("Guest: http://localhost:$port, or http://${LocalAddress.find()}:$port on a phone")
    awaitCancellation()
}
