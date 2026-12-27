package org.oxygen.event.events

import org.oxygen.event.Event

/**
 * Fired from `PlayerControllerMP.syncCurrentPlayItem` right before the slot is synced.
 *
 * [supposedSlot] is the slot the client currently has selected, [modifiedSlot] is what will
 * actually be synced and may be rewritten by a handler.
 */
class ClientSlotChangeEvent(val supposedSlot: Int, var modifiedSlot: Int) : Event()
