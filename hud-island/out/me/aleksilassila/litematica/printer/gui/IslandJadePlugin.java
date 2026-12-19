package me.aleksilassila.litematica.printer.gui;

import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;

/** Optional Jade entrypoint. Never changes the saved tooltip position. */
public final class IslandJadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.addBeforeRenderCallback((element, animation, graphics, accessor) -> {
            PrinterHud.Bounds island = PrinterHud.activeIsland();
            if (island == null) return false;
            var rect = animation.rect;
            if (rect.getRight() <= island.x() || rect.getX() >= island.x()+island.width()
                    || rect.getBottom() <= island.y() || rect.getY() >= island.y()+island.height()) return false;
            int below = island.y() + island.height() + 5;
            int right = island.x() + island.width() + 5;
            if (below + rect.getHeight() <= graphics.guiHeight()) rect.setY(below);
            else if (right + rect.getWidth() <= graphics.guiWidth()) rect.setX(right);
            else rect.setY(Math.max(0,graphics.guiHeight()-rect.getHeight()));
            return false;
        });
    }
}
