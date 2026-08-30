package dev.isxander.controlify.mixins.core;

import dev.isxander.controlify.Controlify;
import dev.isxander.controlify.api.ControlifyApi;
import dev.isxander.controlify.controllermanager.ControllerManager;
import dev.isxander.controlify.utils.MouseMinecraftCallNotifier;
import dev.isxander.controlify.utils.animation.impl.Animator;
import net.minecraft.CrashReport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    //? if >=1.21.2 {
    @Shadow public abstract net.minecraft.client.DeltaTracker getDeltaTracker();
    //?} elif >1.20.6 {
    /*@Shadow public abstract net.minecraft.client.DeltaTracker getTimer();

    @Unique
    public net.minecraft.client.DeltaTracker getDeltaTracker() {
        return getTimer();
    }
    *///?} else {
    /*@Shadow public abstract float getDeltaFrameTime();
    *///?}

    @Shadow @Final public MouseHandler mouseHandler;

    //? if >1.20.1 {
    @Shadow
    public abstract void emergencySaveAndCrash(CrashReport crashReport);
    //?} else {
    /*@Shadow
    public abstract void emergencySave();

    @Shadow
    public abstract CrashReport fillReport(CrashReport theCrash);

    @Unique
    private void emergencySaveAndCrash(CrashReport crashReport) {
        CrashReport filled = this.fillReport(crashReport);
        emergencySave();
        Minecraft.crash(filled);
    }
    *///?}

    // Ideally, this would be done in MouseHandler#releaseMouse, but moving
    // the mouse before the screen init is bad, because some mods (e.g. PuzzleLib)
    // have custom mouse events that call into screens, events that have not been
    // initialised yet in Screen#init. Causing NPEs and many strange issues.
    @Inject(method = "setScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;releaseMouse()V"))
    private void notifyInjectionToNotRun(Screen screen, CallbackInfo ci) {
        ((MouseMinecraftCallNotifier) mouseHandler).imFromMinecraftSetScreen();
    }

    /**
     * Without this, the mouse would be left in the middle of the
     * screen, hovering over whatever is there which would look wrong
     * as there is a focus as well.
     */
    @Inject(method = "setScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;init(Lnet/minecraft/client/Minecraft;II)V", shift = At.Shift.AFTER))
    private void hideMouseAfterRelease(Screen screen, CallbackInfo ci) {
        if (ControlifyApi.get().currentInputMode().isController()) {
            Controlify.instance().hideMouse(true, true);
        }
    }

    @Inject(method = "onGameLoadFinished", at = @At("RETURN"))
    private void initControlifyNow(CallbackInfo ci) {
        try {
            Controlify.instance().initializeControlify();
        } catch (Throwable t) {
            CrashReport report = CrashReport.forThrowable(t, "Failed to initialize Controlify");

            // Further up the stack, any throwable is caught, including ReportedException,
            // so we need to manually crash the game here.
            emergencySaveAndCrash(report);
        }
    }

    /*? if >1.20.4 {*/
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;handleAccumulatedMovement()V"))
    /*?} else {*/
    /*@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;turnPlayer()V"))
    *//*?}*/
    private void doPlayerLook(boolean tick, CallbackInfo ci) {
        Controlify.instance().inGameInputHandler().ifPresent(ih -> ih.processPlayerLook(getTickDelta()));
    }

    @Inject(
            method = "close",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/telemetry/ClientTelemetryManager;close()V",
                    remap = true // override the remap false for the inject method itself
            ),
            remap = false // close inherits from AutoCloseable which is not remapped
    )
    private void onMinecraftClose(CallbackInfo ci) {
        Controlify.instance().getControllerManager().ifPresent(ControllerManager::close);
    }

    @Inject(
            method = "runTick",
            at = @At(
                    value = "INVOKE",
                    /*? if >1.20.6 {*/
                    target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"
                    /*?} else {*/
                    /*target = "Lnet/minecraft/client/renderer/GameRenderer;render(FJZ)V"
                    *//*?}*/
            )
    )
    private void tickAnimator(boolean tick, CallbackInfo ci) {
        Animator.INSTANCE.tick(getTickDelta());
    }

    @Unique
    private float getTickDelta() {
        /*? if >1.20.6 {*/
        return getDeltaTracker().getGameTimeDeltaTicks();
        /*?} else {*/
        /*return getDeltaFrameTime();
        *//*?}*/
    }
}
