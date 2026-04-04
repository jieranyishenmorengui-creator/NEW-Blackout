package kassuk.addon.blackout.utils;

import kassuk.addon.blackout.managers.Managers;
import meteordevelopment.meteorclient.mixininterface.IClientPlayerInteractionManager;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * @author OLEPOSSU
 */

@SuppressWarnings("DataFlowIssue")
public class BOInvUtils {
    private enum TxnType {
        NONE,
        PICK,
        INV,
        EQUIP
    }

    private static int switchedInvSlot = -1;
    private static int switchedHotbar = -1;
    public static int pickSlot = -1;
    private static int equipInvSlot = -1;
    private static int equipSlotId = -1;
    private static TxnType txnType = TxnType.NONE;
    private static long txnStartTime = 0L;
    private static long nextActionTime = 0L;
    private static long actionGapMs = 35L;

    public static boolean isBusy() {
        return txnType != TxnType.NONE;
    }

    public static boolean isEquipTxnActive() {
        return txnType == TxnType.EQUIP;
    }

    public static long getTxnAgeMs() {
        if (txnType == TxnType.NONE || txnStartTime <= 0L) return 0L;
        return System.currentTimeMillis() - txnStartTime;
    }

    public static boolean resetIfStale(long staleMs) {
        if (!isBusy()) return false;
        if (getTxnAgeMs() < Math.max(0L, staleMs)) return false;
        reset();
        return true;
    }

    public static void reset() {
        switchedInvSlot = -1;
        switchedHotbar = -1;
        pickSlot = -1;
        equipInvSlot = -1;
        equipSlotId = -1;
        txnType = TxnType.NONE;
        txnStartTime = 0L;
        nextActionTime = 0L;
    }

    public static void setActionGapMs(long gapMs) {
        actionGapMs = Math.max(0L, gapMs);
    }

    public static long getActionGapMs() {
        return actionGapMs;
    }

    private static boolean canStart() {
        if (mc.player == null || mc.interactionManager == null || mc.getNetworkHandler() == null) return false;
        if (txnType != TxnType.NONE) return false;
        return System.currentTimeMillis() >= nextActionTime;
    }

    private static void markAction() {
        long now = System.currentTimeMillis();
        nextActionTime = now + actionGapMs;
        Managers.HOLDING.modifyStartTime = now;
    }

    public static boolean pickSwitch(int slot) {
        if (slot < 0 || mc.player == null || mc.getNetworkHandler() == null) return false;
        if (txnType != TxnType.NONE) return txnType == TxnType.PICK && pickSlot == slot;
        if (!canStart()) return false;

        pickSlot = slot;
        txnType = TxnType.PICK;
        txnStartTime = System.currentTimeMillis();
        mc.getNetworkHandler().sendPacket(new PickFromInventoryC2SPacket(slot));
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
        markAction();
        return true;
    }

    public static void pickSwapBack() {
        if (txnType != TxnType.PICK || pickSlot < 0 || mc.getNetworkHandler() == null) return;
        mc.getNetworkHandler().sendPacket(new PickFromInventoryC2SPacket(pickSlot));
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
        pickSlot = -1;
        txnType = TxnType.NONE;
        txnStartTime = 0L;
        markAction();
    }

    // Credits to rickyracuun
    public static boolean invSwitch(int slot) {
        if (slot < 0 || mc.player == null || mc.interactionManager == null) return false;
        if (txnType != TxnType.NONE) return txnType == TxnType.INV && switchedInvSlot == slot;
        if (!canStart()) return false;

        ScreenHandler handler = mc.player.currentScreenHandler;
        int handlerSlot = toHandlerSlot(slot, handler);
        if (handlerSlot == -1) return false;

        int hotbar = mc.player.getInventory().selectedSlot;
        mc.interactionManager.clickSlot(handler.syncId, handlerSlot, hotbar, SlotActionType.SWAP, mc.player);
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
        switchedInvSlot = slot;
        switchedHotbar = hotbar;
        txnType = TxnType.INV;
        txnStartTime = System.currentTimeMillis();
        markAction();
        return true;
    }

    public static void swapBack() {
        if (txnType != TxnType.INV || switchedInvSlot < 0 || switchedHotbar < 0 || mc.player == null || mc.interactionManager == null) return;
        ScreenHandler handler = mc.player.currentScreenHandler;
        int handlerSlot = toHandlerSlot(switchedInvSlot, handler);
        if (handlerSlot == -1) {
            switchedInvSlot = -1;
            switchedHotbar = -1;
            txnType = TxnType.NONE;
            txnStartTime = 0L;
            return;
        }

        mc.interactionManager.clickSlot(handler.syncId, handlerSlot, switchedHotbar, SlotActionType.SWAP, mc.player);
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
        switchedInvSlot = -1;
        switchedHotbar = -1;
        txnType = TxnType.NONE;
        txnStartTime = 0L;
        markAction();
    }

    public static boolean equipSwitch(int inventorySlot, int equipSlotId) {
        if (inventorySlot < 0 || equipSlotId < 0 || mc.player == null || mc.interactionManager == null) return false;
        if (txnType != TxnType.NONE) return txnType == TxnType.EQUIP && equipInvSlot == inventorySlot && BOInvUtils.equipSlotId == equipSlotId;
        if (!canStart()) return false;

        ScreenHandler handler = mc.player.currentScreenHandler;
        int handlerSlot = toHandlerSlot(inventorySlot, handler);
        if (handlerSlot == -1) return false;

        if (inventorySlot < 9) {
            mc.interactionManager.clickSlot(handler.syncId, equipSlotId, inventorySlot, SlotActionType.SWAP, mc.player);
        } else {
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(handler.syncId, equipSlotId, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
        }

        equipInvSlot = inventorySlot;
        BOInvUtils.equipSlotId = equipSlotId;
        txnType = TxnType.EQUIP;
        txnStartTime = System.currentTimeMillis();
        markAction();
        return true;
    }

    /**
     * One-shot inventory-to-equipment swap that doesn't keep a rollback transaction active.
     */
    public static boolean equipNow(int inventorySlot, int equipSlotId) {
        if (inventorySlot < 0 || equipSlotId < 0 || mc.player == null || mc.interactionManager == null) return false;
        if (!canStart()) return false;

        ScreenHandler handler = mc.player.currentScreenHandler;
        int handlerSlot = toHandlerSlot(inventorySlot, handler);
        if (handlerSlot == -1) return false;

        if (inventorySlot < 9) {
            mc.interactionManager.clickSlot(handler.syncId, equipSlotId, inventorySlot, SlotActionType.SWAP, mc.player);
        } else {
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(handler.syncId, equipSlotId, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
        }

        markAction();
        return true;
    }

    public static boolean equipSwapBack() {
        if (txnType != TxnType.EQUIP || equipInvSlot < 0 || equipSlotId < 0 || mc.player == null || mc.interactionManager == null) return false;

        ScreenHandler handler = mc.player.currentScreenHandler;
        int handlerSlot = toHandlerSlot(equipInvSlot, handler);
        if (handlerSlot == -1) {
            equipInvSlot = -1;
            equipSlotId = -1;
            txnType = TxnType.NONE;
            txnStartTime = 0L;
            return false;
        }

        if (equipInvSlot < 9) {
            mc.interactionManager.clickSlot(handler.syncId, equipSlotId, equipInvSlot, SlotActionType.SWAP, mc.player);
        } else {
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(handler.syncId, equipSlotId, 0, SlotActionType.PICKUP, mc.player);
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
        }

        equipInvSlot = -1;
        equipSlotId = -1;
        txnType = TxnType.NONE;
        txnStartTime = 0L;
        markAction();
        return true;
    }

    private static int toHandlerSlot(int inventorySlot, ScreenHandler handler) {
        if (handler == null || inventorySlot < 0 || inventorySlot > 35) return -1;

        // Player inventory screen (syncId 0) has fixed slot ids:
        // main inventory 9-35, hotbar 36-44. Do not use generic tail mapping here.
        if (handler.syncId == 0 && handler.slots.size() >= 45) {
            if (inventorySlot < 9) return 36 + inventorySlot;
            return inventorySlot;
        }

        int playerBase = handler.slots.size() - 36;
        if (playerBase < 0) return -1;

        // Inventory index: 0-8 hotbar, 9-35 main inventory.
        // Handler tail layout: main inventory(27) then hotbar(9).
        if (inventorySlot < 9) return playerBase + 27 + inventorySlot;
        return playerBase + (inventorySlot - 9);
    }
}
