package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.core.showsSprite
import io.github.nghorbani.ledbadge.data.ProjectStore

/** How many saved projects show the sprite [name], read with [layout] the way the badge's text is laid out. */
suspend fun countSpriteUses(store: ProjectStore, layout: TextLayout, name: String): Int =
    store.list().count { info -> store.load(info.id)?.let { layout.showsSprite(it, name) } == true }
