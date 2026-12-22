package com.prism.music.family

import android.content.Context
import android.os.Bundle
import com.prism.family.FamilyDoor
import com.prism.family.FamilyDoorProvider
import com.prism.music.PrismApp
import com.prism.music.R
import com.prism.music.tr

/** Prism Music's family door ([FamilyDoor]): what other Prism apps, and only they, may see of it. */
class MusicDoor : FamilyDoorProvider() {
    override fun answer(context: Context, method: String, arg: String?): Bundle? {
        val c = (context.applicationContext as? PrismApp)?.container ?: return null
        DoorLists.tell(c)
        return when (method) {
            FamilyDoor.HELLO -> Bundle().apply {
                putString(FamilyDoor.NAME, tr(R.string.app_name))
                putStringArray(FamilyDoor.OFFERS, OFFERS)
                putIntArray(FamilyDoor.COLORS, DoorLook.colors(c))
            }
            FamilyDoor.NOW -> DoorNow.now(c, arg)
            FamilyDoor.NEWS -> DoorNow.news(c)
            FamilyDoor.LOOK -> DoorLook.look(c)
            FamilyDoor.SHELF -> DoorLists.shelf(c)
            FamilyDoor.ACTIONS -> DoorLists.actions(c)
            FamilyDoor.FIND -> DoorLists.find(c, arg.orEmpty())
            FamilyDoor.ITEM -> DoorLists.item(c, arg.orEmpty())
            else -> null
        }
    }

    companion object {
        val OFFERS = arrayOf(
            FamilyDoor.HELLO, FamilyDoor.NOW, FamilyDoor.NEWS, FamilyDoor.LOOK, FamilyDoor.SHELF, FamilyDoor.ACTIONS, FamilyDoor.FIND, FamilyDoor.ITEM,
        )
    }
}
