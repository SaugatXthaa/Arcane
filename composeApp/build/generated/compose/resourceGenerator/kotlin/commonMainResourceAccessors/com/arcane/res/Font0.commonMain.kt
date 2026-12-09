@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)

package com.arcane.res

import kotlin.OptIn
import kotlin.String
import kotlin.collections.MutableMap
import org.jetbrains.compose.resources.FontResource
import org.jetbrains.compose.resources.InternalResourceApi

private object CommonMainFont0 {
  public val roboto: FontResource by 
      lazy { init_roboto() }
}

@InternalResourceApi
internal fun _collectCommonMainFont0Resources(map: MutableMap<String, FontResource>) {
  map.put("roboto", CommonMainFont0.roboto)
}

public val Res.font.roboto: FontResource
  get() = CommonMainFont0.roboto

private fun init_roboto(): FontResource = org.jetbrains.compose.resources.FontResource(
  "font:roboto",
    setOf(
      org.jetbrains.compose.resources.ResourceItem(setOf(),
    "composeResources/com.arcane.res/font/roboto.ttf", -1, -1),
    )
)
