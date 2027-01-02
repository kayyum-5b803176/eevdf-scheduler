package com.eevdf.capabilities.tasklinks

/**
 * The links that a task is seen through, written as one text: the nearest first, for example `h2>h1` for a hardlink h2 in a group that is itself
 * seen through the hardlink h1 (7.98.30). With one link it is just the id of that link, with none it is null. Everybody passes it on as it is;
 * only who needs the single links takes it apart, and only here.
 */
object Way {
    private const val THEN = ">"

    /** Seen through [link], in a group that is seen through [above]. */
    fun of(link: String?, above: String?): String? = if (link == null) above else if (above == null) link else link + THEN + above

    fun of(links: List<String>): String? = links.takeIf { it.isNotEmpty() }?.joinToString(THEN)

    fun links(way: String?): List<String> = way?.split(THEN).orEmpty()

    /** The link whose own settings count, for example what it hides. */
    fun nearest(way: String?): String? = way?.substringBefore(THEN)
}
