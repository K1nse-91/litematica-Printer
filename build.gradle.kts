plugins {
    id("maven-publish")
    id("net.fabricmc.fabric-loom") version "1.16.3" apply false
    id("net.fabricmc.fabric-loom-remap") version "1.16.3" apply false

    // https://github.com/ReplayMod/preprocessor
    // https://github.com/Fallen-Breath/preprocessor
    // https://jitpack.io/#Fallen-Breath/preprocessor
    id("com.replaymod.preprocess") version "c5abb4fb12"
}

preprocess {
    strictExtraMappings.set(false)

    val mc12111 = createNode("1.21.11", 1_21_11, "mojang")
    val mc260102 = createNode("26.1.2", 26_01_02, "mojang")
    val mc260200 = createNode("26.2", 26_02_00, "mojang")
    val mc260300 = createNode("26.3", 26_03_00, "mojang")

    mc12111.link(mc260102, file("versions/mapping-1.21.11-26.1.2.txt"))
    mc260102.link(mc260200, file("versions/mapping-26.1.2-26.2.txt"))
    mc260200.link(mc260300, file("versions/mapping-26.2-26.3.txt"))

    // See https://github.com/Fallen-Breath/fabric-mod-template/blob/1d72d77a1c5ce0bf060c2501270298a12adab679/build.gradle#L55-L63
    for (node in getNodes()) {
        findProject(node.project)
            ?.ext
            ?.set("mcVersion", node.mcVersion)
    }
}
