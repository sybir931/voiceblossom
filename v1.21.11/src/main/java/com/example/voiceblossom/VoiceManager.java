package com.example.voiceblossom;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** All the server-side logic for the Closed Eyeblossom of The Voice. */
public final class VoiceManager {
    // ---- tweak these -------------------------------------------------------
    static final int FREEZE_TICKS   = 7 * 20;   // right-click: frozen for 7s
    static final int GRAB_COOLDOWN  = 20 * 20;  // gravity control cooldown: 20s (starts on release)
    static final int GRAB_MAX_TICKS = 10 * 20;  // max time you can hold someone
    static final int CONTROL_TICKS  = 15 * 20;  // hit: they mimic you for 15s
    // -----------------------------------------------------------------------

    private static final Map<UUID, Frozen>  FROZEN   = new HashMap<>(); // key = victim
    private static final Map<UUID, Grab>    GRABS    = new HashMap<>(); // key = holder
    private static final Map<UUID, Integer> GRAB_READY = new HashMap<>(); // key = holder -> tick when ready
    private static final Map<UUID, Control> CONTROLS = new HashMap<>(); // key = controller

    private VoiceManager() {}

    static void clear() {
        FROZEN.clear(); GRABS.clear(); GRAB_READY.clear(); CONTROLS.clear();
    }

    private static int now(Entity e) {
        return e.level().getServer().getTickCount();
    }

    private static void say(ServerPlayer p, String msg, ChatFormatting color) {
        p.displayClientMessage(Component.literal(msg).withStyle(color), true);
    }

    private static boolean isGrabbed(Entity e) {
        for (Grab g : GRABS.values()) if (g.target == e) return true;
        return false;
    }

    // ======================= 1) FREEZE =======================================
    private static final class Frozen {
        final LivingEntity target; int end; double x, y, z; boolean lockY; boolean hadNoAi;
        Frozen(LivingEntity t, int end) { this.target = t; this.end = end; }
    }

    static void freeze(ServerPlayer user, LivingEntity target) {
        if (isGrabbed(target)) return;
        int now = now(user);
        Frozen f = FROZEN.get(target.getUUID());
        if (f == null) {
            f = new Frozen(target, now + FREEZE_TICKS);
            f.x = target.getX(); f.y = target.getY(); f.z = target.getZ();
            f.lockY = target.onGround();
            if (target instanceof Mob m) { f.hadNoAi = m.isNoAi(); m.setNoAi(true); }
            FROZEN.put(target.getUUID(), f);
        } else {
            f.end = now + FREEZE_TICKS; // refresh
        }
        if (target instanceof ServerPlayer) {
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, FREEZE_TICKS, 6, false, false, false));
        }
        if (target.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.ENCHANT, target.getX(), target.getY() + 1, target.getZ(), 30, 0.4, 0.6, 0.4, 0.5);
            sl.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.5f, 0.6f);
        }
        say(user, "\"Be still.\"", ChatFormatting.LIGHT_PURPLE);
    }

    private static void unfreeze(Frozen f) {
        if (f.target instanceof Mob m && !f.hadNoAi) m.setNoAi(false);
        if (f.target instanceof ServerPlayer) f.target.removeEffect(MobEffects.SLOWNESS);
    }

    private static void unfreeze(Entity e) {
        Frozen f = FROZEN.remove(e.getUUID());
        if (f != null) unfreeze(f);
    }

    // ======================= 2) GRAVITY CONTROL ==============================
    private static final class Grab {
        final LivingEntity target; final double dist; final int end; final boolean hadNoGravity;
        Grab(LivingEntity t, double dist, int end, boolean ng) { this.target = t; this.dist = dist; this.end = end; this.hadNoGravity = ng; }
    }

    static boolean hasGrab(ServerPlayer p) { return GRABS.containsKey(p.getUUID()); }

    static void toggleGrab(ServerPlayer holder, LivingEntity target) {
        if (hasGrab(holder)) { releaseGrab(holder); return; }
        int now = now(holder);
        int ready = GRAB_READY.getOrDefault(holder.getUUID(), 0);
        if (now < ready) {
            say(holder, "Gravity control recharging: " + ((ready - now + 19) / 20) + "s", ChatFormatting.RED);
            return;
        }
        if (isGrabbed(target)) return;
        unfreeze(target);
        double dist = Mth.clamp(holder.distanceTo(target), 3.0, 12.0);
        GRABS.put(holder.getUUID(), new Grab(target, dist, now + GRAB_MAX_TICKS, target.isNoGravity()));
        target.setNoGravity(true);
        say(holder, "Gravity is yours. Look around to move them - Shift + Right-click to release.", ChatFormatting.LIGHT_PURPLE);
    }

    static void releaseGrab(ServerPlayer holder) {
        Grab g = GRABS.remove(holder.getUUID());
        if (g != null) endGrab(holder.getUUID(), holder, g);
    }

    private static void endGrab(UUID holderId, ServerPlayer holderOrNull, Grab g) {
        g.target.setNoGravity(g.hadNoGravity);
        g.target.resetFallDistance();
        GRAB_READY.put(holderId, now(g.target) + GRAB_COOLDOWN);
        if (holderOrNull != null) say(holderOrNull, "Released. Gravity control on cooldown (20s).", ChatFormatting.GRAY);
    }

    // ======================= 3) MIND CONTROL (on hit) ========================
    private static final class Control {
        final LivingEntity target; final int end; boolean wasGround, wasSwinging; double lastY;
        Control(LivingEntity t, int end) { this.target = t; this.end = end; }
    }

    static InteractionResult onAttack(Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit) {
        if (player instanceof ServerPlayer sp && !sp.isSpectator()
                && entity instanceof LivingEntity target
                && sp.getItemInHand(hand).is(VoiceBlossomMod.VOICE_BLOSSOM)) {
            Control c = new Control(target, now(sp) + CONTROL_TICKS);
            c.wasGround = sp.onGround(); c.lastY = sp.getY(); c.wasSwinging = sp.swinging;
            CONTROLS.put(sp.getUUID(), c);
            say(sp, "They hear your Voice. Jump and swing - they will follow.", ChatFormatting.LIGHT_PURPLE);
        }
        return InteractionResult.PASS; // let the normal hit happen too
    }

    private static void mimicJump(LivingEntity t) {
        if (!t.onGround()) return;
        Vec3 v = t.getDeltaMovement();
        t.setDeltaMovement(v.x, 0.42, v.z);
        t.hurtMarked = true; // sync velocity to clients
    }

    // ======================= tick ============================================
    static void tick(MinecraftServer server) {
        int now = server.getTickCount();

        // --- freezes
        for (Iterator<Frozen> it = FROZEN.values().iterator(); it.hasNext();) {
            Frozen f = it.next();
            if (f.target.isRemoved() || !f.target.isAlive() || now >= f.end) { unfreeze(f); it.remove(); continue; }
            if (f.target instanceof ServerPlayer p) {
                double dx = p.getX() - f.x, dz = p.getZ() - f.z;
                boolean up = f.lockY && p.getY() > f.y + 0.01;
                if (dx * dx + dz * dz > 1.0E-4 || up) {
                    p.connection.teleport(f.x, up ? f.y : p.getY(), f.z, p.getYRot(), p.getXRot());
                }
            } else {
                Vec3 v = f.target.getDeltaMovement();
                f.target.setDeltaMovement(0, Math.min(0, v.y), 0);
            }
        }

        // --- gravity grabs
        for (Iterator<Map.Entry<UUID, Grab>> it = GRABS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Grab> e = it.next();
            Grab g = e.getValue();
            ServerPlayer holder = server.getPlayerList().getPlayer(e.getKey());
            if (holder == null || holder.isRemoved() || !holder.isAlive()
                    || g.target.isRemoved() || !g.target.isAlive()
                    || g.target.level() != holder.level() || now >= g.end) {
                endGrab(e.getKey(), holder, g);
                it.remove();
                continue;
            }
            Vec3 goal = holder.getEyePosition().add(holder.getLookAngle().scale(g.dist));
            Vec3 want = new Vec3(goal.x, goal.y - g.target.getBbHeight() / 2.0, goal.z);
            Vec3 cur = g.target.position();
            Vec3 next = cur.add(want.subtract(cur).scale(0.6)); // smooth follow
            AABB moved = g.target.getBoundingBox().move(next.subtract(cur));
            if (g.target.level().noCollision(g.target, moved)) { // don't shove them into walls
                if (g.target instanceof ServerPlayer sp) {
                    sp.connection.teleport(next.x, next.y, next.z, sp.getYRot(), sp.getXRot());
                } else {
                    g.target.setPos(next);
                }
            }
            g.target.setDeltaMovement(Vec3.ZERO);
            g.target.hurtMarked = true;
            g.target.resetFallDistance();
        }

        // --- mimic control
        for (Iterator<Map.Entry<UUID, Control>> it = CONTROLS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Control> e = it.next();
            Control c = e.getValue();
            ServerPlayer holder = server.getPlayerList().getPlayer(e.getKey());
            if (holder == null || holder.isRemoved() || !holder.isAlive()
                    || c.target.isRemoved() || !c.target.isAlive() || now >= c.end) {
                if (holder != null) say(holder, "Your Voice fades.", ChatFormatting.GRAY);
                it.remove();
                continue;
            }
            boolean ground = holder.onGround();
            double y = holder.getY();
            if (c.wasGround && !ground && y > c.lastY + 0.01) mimicJump(c.target);   // you jump -> they jump
            boolean sw = holder.swinging;
            if (sw && !c.wasSwinging) c.target.swing(InteractionHand.MAIN_HAND);      // you swing -> they swing
            c.wasGround = ground; c.lastY = y; c.wasSwinging = sw;
        }
    }
}
