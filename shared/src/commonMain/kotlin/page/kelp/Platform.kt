package page.kelp

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform