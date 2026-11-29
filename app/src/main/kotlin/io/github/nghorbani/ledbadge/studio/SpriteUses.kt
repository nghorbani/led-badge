package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.core.showsSprite
import io.github.nghorbani.ledbadge.data.ProjectStore

/**
 * How many saved projects show the sprite [name], read with [layout] the way the badge's text is laid
 * out. The [open] project (its id and content) counts as it is on screen: its latest edit may not be
 * on disk yet, or its save may have failed.
 */
suspend fun countSpriteUses(store: ProjectStore, layout: TextLayout, name: String, open: Pair<String, Project>? = null): Int =
    store.list().count { info ->
        val project = if (open != null && info.id == open.first) open.second else store.load(info.id)
        project?.let { layout.showsSprite(it, name) } == true
    }
