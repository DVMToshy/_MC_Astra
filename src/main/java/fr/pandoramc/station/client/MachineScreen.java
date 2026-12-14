package fr.pandoramc.station.client;

import fr.pandoramc.station.MachineMenu;
import fr.pandoramc.station.StationNetwork;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Écran joueur d'une station : 9 entrées → 9 sorties, flèche animée pendant la fabrication,
 * liste des recettes possibles, et mini-jeu (QTE) pour les recettes qui en demandent un.
 */
public class MachineScreen extends RecipeListScreen<MachineMenu> {
    private static final int ARROW_X = 101;
    private static final int ARROW_Y = MachineMenu.MACHINE_Y + 19;
    private static final int BUTTON_X = 88;
    private static final int BUTTON_Y = MachineMenu.MACHINE_Y + 40;
    private static final int BUTTON_W = 54;

    private Qte game;
    private long resultAt = 0;
    private boolean resultGood = false;
    private float shownProgress = 0;

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, MachineMenu.WIDTH, MachineMenu.INV_Y + 82, 8, MachineMenu.LIST_Y, 208, 62,
                MachineMenu.INV_X, MachineMenu.INV_Y);
    }

    // --- Liste --------------------------------------------------------------------------

    @Override
    boolean shows(StationRecipe recipe) {
        return recipe.isUsableByMachine();
    }

    @Override
    int inputsX() {
        return 4;
    }

    @Override
    int inputCols() {
        return 5;
    }

    @Override
    int arrowX() {
        return 96;
    }

    @Override
    int outputsX() {
        return 130;
    }

    @Override
    int outputCols() {
        return 3;
    }

    @Override
    boolean arrowRunning(int index) {
        return index == menu.activeRecipe();
    }

    @Override
    int rowColor(int index, StationRecipe recipe, boolean hovered) {
        if (index == menu.activeRecipe()) return 0x2A7BD88F;
        return hovered ? 0x22FFFFFF : 0x0EFFFFFF;
    }

    @Override
    void drawRowExtra(GuiGraphics g, int index, StationRecipe recipe, int x, int y, int h, boolean hovered,
                      int mouseX, int mouseY) {
        String time = recipe.seconds + " s";
        g.drawString(font, time, x + listW - 3 - font.width(time), y + h / 2 - (recipe.qte != 0 ? 8 : 4), Ui.MUTED, false);
        if (recipe.qte != StationRecipe.QTE_NONE) {
            String qte = StationRecipe.QTE_NAMES[recipe.qte].substring(0, 1);
            int qx = x + listW - 12;
            g.fill(qx, y + h / 2 + 1, qx + 9, y + h / 2 + 10, 0x40FFFFFF);
            g.drawCenteredString(font, qte, qx + 5, y + h / 2 + 2, Ui.TEXT);
        }
    }

    // --- Machine ------------------------------------------------------------------------

    private StationRecipe recipe(int index) {
        var list = menu.config().recipes;
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    private boolean canStartQte() {
        return game == null && recipe(menu.waitingQte()) != null;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        super.renderBg(g, partialTick, mouseX, mouseY);
        int x = leftPos;
        int y = topPos;
        boolean running = menu.activeRecipe() >= 0;
        float target = running ? menu.progress() : 0;
        shownProgress = target < shownProgress ? target : shownProgress + (target - shownProgress) * 0.25F;
        Ui.arrow(g, x + ARROW_X, y + ARROW_Y, Math.round(shownProgress), running);

        if (canStartQte()) {
            int bx = x + BUTTON_X;
            int by = y + BUTTON_Y;
            boolean over = mouseX >= bx && mouseX < bx + BUTTON_W && mouseY >= by && mouseY < by + 14;
            float pulse = 0.5F + 0.5F * (float) Math.sin(Util.getMillis() / 260.0);
            g.fill(bx, by, bx + BUTTON_W, by + 14, Ui.alpha(0xFFFFFF, over ? 0.42F : 0.18F + 0.14F * pulse));
            g.drawCenteredString(font, "Fabriquer", bx + BUTTON_W / 2, by + 3, Ui.TEXT);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY);
        int cx = ARROW_X + 14;
        StationRecipe active = recipe(menu.activeRecipe());
        long sinceResult = Util.getMillis() - resultAt;
        if (resultAt > 0 && sinceResult < 1500) {
            g.drawCenteredString(font, resultGood ? "Réussi !" : "Raté…", cx, BUTTON_Y + 3, resultGood ? Ui.GOOD : Ui.BAD);
        } else if (active != null) {
            g.drawCenteredString(font, menu.progress() + " %", cx, ARROW_Y - 11, Ui.TEXT);
            int left = Math.max(0, active.seconds - active.seconds * menu.progress() / 100);
            g.drawCenteredString(font, left + " s", cx, BUTTON_Y + 3, Ui.MUTED);
        } else if (!canStartQte() && game == null) {
            StationRecipe waiting = recipe(menu.waitingQte());
            if (waiting == null) g.drawCenteredString(font, "·  ·  ·", cx, BUTTON_Y + 3, Ui.MUTED);
        }
        if (canStartQte()) {
            String name = StationRecipe.QTE_NAMES[recipe(menu.waitingQte()).qte];
            g.drawCenteredString(font, name, cx, ARROW_Y - 11, Ui.MUTED);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (game == null) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xA0000000);
        game.render(g, font, leftPos + (imageWidth - Qte.W) / 2, topPos + 40);
        g.pose().popPose();
        if (game.state != Qte.State.RUNNING) finish(game.state == Qte.State.SUCCESS);
    }

    private void send(int action) {
        if (minecraft != null && minecraft.gameMode != null) {
            PacketDistributor.sendToServer(new StationNetwork.MenuActionPayload(menu.containerId, action));
        }
    }

    private void finish(boolean success) {
        game = null;
        resultAt = Util.getMillis();
        resultGood = success;
        send(success ? MachineMenu.ACTION_QTE_SUCCESS : MachineMenu.ACTION_QTE_FAIL);
    }

    // --- Entrées ------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (game != null) {
            game.click(button);
            return true;
        }
        int bx = leftPos + BUTTON_X;
        int by = topPos + BUTTON_Y;
        if (button == 0 && canStartQte() && mouseX >= bx && mouseX < bx + BUTTON_W && mouseY >= by && mouseY < by + 14) {
            clickSound();
            send(MachineMenu.ACTION_QTE_START);
            game = Qte.create(recipe(menu.waitingQte()).qte);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (game != null) {
            game.unclick(button);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return game != null || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (game != null) {
            if (keyCode == 256) { // Échap : abandon
                game.state = Qte.State.FAIL;
            } else {
                game.press(keyCode);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (game != null) {
            game.release(keyCode);
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }
}
