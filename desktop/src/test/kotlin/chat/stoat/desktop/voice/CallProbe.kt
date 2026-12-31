package chat.stoat.desktop.voice

import java.io.File

/** Joins a call and does what stdin says: "mute", "unmute", "deafen", "hear", "volume 0.5", "devices", "leave". */
fun main(args: Array<String>) {
    val (url, tokenFile) = args
    var last: RoomState? = null
    var pictures = 0
    val room = CallRoom(
        onChange = { if (it != last) println("STATE $it").also { _ -> last = it } },
        onPicture = { sid, picture -> if (pictures++ % 30 == 0) println("PICTURE $sid ${picture.width}x${picture.height} $pictures") },
    )
    room.join(url, File(tokenFile).readText().trim())
    println("JOINED ${room.self}")
    while (true) {
        val line = readlnOrNull() ?: break
        when (val word = line.substringBefore(' ')) {
            "mute", "unmute" -> room.setMuted(word == "mute")
            "deafen", "hear" -> room.sound.isDeafened = word == "deafen"
            "volume" -> room.setVolumes { _, _ -> line.substringAfter(' ').toFloat() }
            "devices" -> println("MICS ${SoundDevices.microphones()} SPEAKERS ${SoundDevices.speakers()}")
            "leave" -> break
        }
        println("DID $line")
    }
    room.leave()
    println("LEFT")
}
