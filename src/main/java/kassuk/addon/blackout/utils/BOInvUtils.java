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
    private static int switchedInvSlot = -1;
    private static int switchedHotbar = -1;
    public static int pickSlot = -1;

    public static boolean pickSwitch(int slot) {
        if (slot >= 0 && mc.player != null && mc.getNetworkHandler() != null) {
            Managers.HOLDING.modifyStartTime = System.currentTimeMillis();
            pickSlot = slot;
            mc.getNetworkHandler().sendPacket(new PickFromInventoryC2SPacket(slot));
            ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();

            return true;
        }
        return false;
    }
    public static void pickSwapBack() {
        if (pickSlot >= 0 && mc.getNetworkHandler() != null) {
            mc.getNetworkHandler().sendPacket(new PickFromInventoryC2SPacket(pickSlot));
            ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
            pickSlot = -1;
        }
    }

    // Credits to rickyracuun
    public static boolean invSwitch(int slot) {
        if (slot >= 0 && mc.player != null && mc.interactionManager != null) {
            ScreenHandler handler = mc.player.currentScreenHandler;
            int handlerSlot = toHandlerSlot(slot, handler);
            if (handlerSlot == -1) return false;

            int hotbar = mc.player.getInventory().selectedSlot;
            mc.interactionManager.clickSlot(handler.syncId, handlerSlot, hotbar, SlotActionType.SWAP, mc.player);
            ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
            switchedInvSlot = slot;
            switchedHotbar = hotbar;
            return true;
        }
        return false;
    }

    public static void swapBack() {
        if (switchedInvSlot < 0 || switchedHotbar < 0 || mc.player == null || mc.interactionManager == null) return;
        ScreenHandler handler = mc.player.currentScreenHandler;
        int handlerSlot = toHandlerSlot(switchedInvSlot, handler);
        if (handlerSlot == -1) {
            switchedInvSlot = -1;
            switchedHotbar = -1;
            return;
        }

        mc.interactionManager.clickSlot(handler.syncId, handlerSlot, switchedHotbar, SlotActionType.SWAP, mc.player);
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
        switchedInvSlot = -1;
        switchedHotbar = -1;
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
