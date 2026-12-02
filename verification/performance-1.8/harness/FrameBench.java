package net.dusmp.probe;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL33.*;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** External observation-only retail fixture. OpenGL timestamps are read back asynchronously. */
@Mod(value = "duos_compact_hats_fixture", dist = Dist.CLIENT)
public final class FrameBench {
  record Window(int w, int h, String mode) {}

  static final class Sample {
    String key;
    long start, wall, gpu;
    boolean exposure;

    Sample(String key, long start) {
      this.key = key;
      this.start = start;
    }
  }

  record Pending(int slot, Sample row) {}

  final ArrayList<Window> plan = new ArrayList<>();
  final ArrayList<Sample> samples = new ArrayList<>(100000);
  final ArrayDeque<Integer> free = new ArrayDeque<>();
  final ArrayDeque<Pending> pending = new ArrayDeque<>();
  final int[] begin = new int[40], end = new int[40];
  final ArrayList<String> proof = new ArrayList<>();
  int phase, index = -1, stageTicks, measuredTicks, shots, glSkipped;
  long phaseTime;
  int written;
  final int requestedWidth = Integer.getInteger("duos.bench.width", 1280);
  final int requestedHeight = requestedWidth == 1920 ? 1080 : 720;
  Window current;
  String key;
  Sample last, frame;
  int slot;
  Object shutter;
  Field shutterPhase;
  String before;
  boolean failed;
  static Method chatModes, chatOpen, chatReady, chatTick, chatEvidence;

  public FrameBench() {
    NeoForge.EVENT_BUS.addListener(this::tick);
    NeoForge.EVENT_BUS.addListener(this::pre);
    NeoForge.EVENT_BUS.addListener(this::post);
  }

  static Object field(Object o, String name) throws Exception {
    var f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  static void phone(Minecraft m, String page) throws Exception {
    var f = Class.forName("net.dusmp.phone.Handset").getDeclaredMethod("open", String.class);
    f.setAccessible(true);
    f.invoke(null, page);
  }

  static AbstractWidget widget(Minecraft m, String label) {
    if (m.screen == null) return null;
    return m.screen.children().stream()
        .filter(c -> c instanceof AbstractWidget w && w.getMessage().getString().equals(label))
        .map(c -> (AbstractWidget) c)
        .findFirst()
        .orElse(null);
  }

  static void press(Minecraft m, String label) {
    var b = widget(m, label);
    if (b == null || !b.active) throw new AssertionError("Missing button " + label);
    double x = b.getX() + b.getWidth() / 2., y = b.getY() + b.getHeight() / 2.;
    if (!m.screen.mouseClicked(x, y, 0)) throw new AssertionError("Missed button " + label);
    if (m.screen != null) m.screen.mouseReleased(x, y, 0);
  }

  void note(String msg) {
    System.out.println("FRAMEBENCH " + msg);
    proof.add(msg);
  }

  boolean chat() {
    return current != null
        && Set.of("global_rich", "gallery_scroll", "quack_scroll", "social_scroll")
            .contains(current.mode);
  }

  boolean camera() {
    return current.mode.contains("finder") || current.mode.contains("shutter");
  }

  boolean shooting() {
    return current != null && current.mode.contains("shutter");
  }

  void switchPhase(int n) {
    phase = n;
    stageTicks = 0;
    phaseTime = System.nanoTime();
  }

  void probeGl() {
    if (!org.lwjgl.opengl.GL.getCapabilities().OpenGL33)
      throw new AssertionError("GPU timestamp queries require OpenGL 3.3");
    for (int i = 0; i < begin.length; i++) {
      begin[i] = glGenQueries();
      end[i] = glGenQueries();
      free.add(i);
    }
    note(
        "OpenGL="
            + glGetString(GL_VERSION)
            + " | renderer="
            + glGetString(GL_RENDERER)
            + " | vendor="
            + glGetString(GL_VENDOR));
  }

  void drain(boolean wait) {
    while (!pending.isEmpty()) {
      var p = pending.peek();
      int s = p.slot;
      if (!wait && glGetQueryObjecti(end[s], GL_QUERY_RESULT_AVAILABLE) == 0) return;
      long a = glGetQueryObjectui64(begin[s], GL_QUERY_RESULT);
      long b = glGetQueryObjectui64(end[s], GL_QUERY_RESULT);
      p.row.gpu = b - a;
      free.add(s);
      pending.remove();
    }
  }

  void pre(RenderFrameEvent.Pre event) {
    long now = System.nanoTime();
    if (last != null && Objects.equals(last.key, key)) last.wall = now - last.start;
    last = null;
    frame = null;
    drain(false);
    if (key == null) return;
    frame = new Sample(key, now);
    last = frame;
    samples.add(frame);
    slot = free.isEmpty() ? -1 : free.remove();
    if (slot >= 0) glQueryCounter(begin[slot], GL_TIMESTAMP);
    else glSkipped++;
    try {
      before = shutterPhase == null ? "" : shutterPhase.get(shutter).toString();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  void post(RenderFrameEvent.Post event) {
    if (frame == null) return;
    if (slot >= 0) {
      glQueryCounter(end[slot], GL_TIMESTAMP);
      pending.add(new Pending(slot, frame));
    }
    try {
      frame.exposure =
          shutterPhase != null
              && before.equals("FLASHING")
              && shutterPhase.get(shutter).toString().equals("FADING");
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
    frame = null;
  }

  void startPlan() throws Exception {
    String[] social = {};
    if (!Boolean.getBoolean("duos.bench.cameraOnly")) {
      var c = Class.forName("net.dusmp.probe.FrameChat");
      chatModes = c.getDeclaredMethod("modes");
      chatOpen = c.getDeclaredMethod("open", Minecraft.class, String.class);
      chatReady = c.getDeclaredMethod("ready", Minecraft.class, String.class);
      chatTick = c.getDeclaredMethod("tick", Minecraft.class, String.class, int.class);
      chatEvidence = c.getDeclaredMethod("evidence", Minecraft.class, String.class);
      social = (String[]) chatModes.invoke(null);
    }
    var modes =
        new ArrayList<>(
            List.of(
                "gameplay_start",
                "home",
                "phone_finder",
                "phone_shutter",
                "physical_finder",
                "physical_shutter"));
    modes.addAll(Arrays.asList(social));
    modes.add("gameplay_end");
    for (String mode : modes) plan.add(new Window(requestedWidth, requestedHeight, mode));
  }

  void next(Minecraft m) throws Exception {
    key = null;
    last = null;
    shutter = null;
    shutterPhase = null;
    m.setScreen(null);
    if (++index >= plan.size()) {
      finish(m);
      return;
    }
    current = plan.get(index);
    var w = m.getWindow();
    if (w.getWidth() != current.w || w.getHeight() != current.h) {
      GLFW.glfwSetWindowSize(w.getWindow(), current.w, current.h);
      m.resizeDisplay();
    }
    note("preparing " + current);
    shots = 0;
    measuredTicks = 0;
    if (current.mode.startsWith("physical")) {
      m.getConnection()
          .sendCommand("item replace entity @s weapon.mainhand with camerapture:camera");
    }
    if (current.mode.startsWith("gameplay"))
      m.getConnection().sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
    if (current.mode.equals("home")) phone(m, "Home");
    else if (current.mode.startsWith("phone_")) {
      phone(m, "Home");
      press(m, "Camera");
    } else if (chat()) chatOpen.invoke(null, m, current.mode);
    switchPhase(4);
  }

  boolean ready(Minecraft m) throws Exception {
    if (m.getMainRenderTarget().width != current.w || m.getMainRenderTarget().height != current.h)
      throw new AssertionError(
          "Unexpected actual framebuffer "
              + m.getMainRenderTarget().width
              + "×"
              + m.getMainRenderTarget().height);
    if (chat()) return (boolean) chatReady.invoke(null, m, current.mode);
    if (current.mode.equals("home")) return widget(m, "Camera") != null;
    if (current.mode.startsWith("gameplay")) return m.screen == null;
    if (current.mode.startsWith("physical") && m.screen == null) {
      if (m.player.getMainHandItem().getItem().toString().contains("camera"))
        KeyMapping.click(m.options.keyUse.getKey());
      return false;
    }
    return widget(m, "Shutter") != null
        && (boolean) field(m.screen, "physical") == current.mode.startsWith("physical");
  }

  void describe(Minecraft m) throws Exception {
    String extra = "";
    if (camera()) {
      var f = field(m.screen, "finder");
      extra = " LCD=" + field(m.screen, "lcd") + " texture=" + (field(f, "preview") != null);
      if (!current.mode.startsWith("physical") && field(f, "preview") == null)
        throw new AssertionError("phone GPU preview missing");
    }
    var entities = 0;
    for (var entity : m.level.entitiesForRendering()) entities++;
    note(
        "sample "
            + current
            + " windowGuiScale="
            + m.getWindow().getGuiScale()
            + " GUI="
            + m.getWindow().getGuiScaledWidth()
            + "x"
            + m.getWindow().getGuiScaledHeight()
            + " screen="
            + (m.screen == null ? "game" : m.screen.getClass().getSimpleName())
            + " loadedChunks="
            + m.level.getChunkSource().getLoadedChunksCount()
            + " entities="
            + entities
            + extra);
  }

  void checkpoint(Minecraft m) throws Exception {
    drain(true);
    Path target = m.gameDirectory.toPath();
    var file = target.resolve("frames.csv");
    var csv = new StringBuilder();
    if (written == 0) csv.append("scenario,wall_ns,gpu_ns,exposure\n");
    while (written < samples.size()) {
      var r = samples.get(written++);
      if (r.wall > 0)
        csv.append(r.key)
            .append(',')
            .append(r.wall)
            .append(',')
            .append(r.gpu)
            .append(',')
            .append(r.exposure ? 1 : 0)
            .append('\n');
    }
    Files.writeString(file, csv, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    Files.write(target.resolve("evidence.txt"), proof);
  }

  void finish(Minecraft m) throws Exception {
    switchPhase(9);
    key = null;
    note("completed frames=" + samples.size() + " exhaustedTimestampSlots=" + glSkipped);
    checkpoint(m);
    Files.writeString(m.gameDirectory.toPath().resolve("result.txt"), "PASS");
    m.stop();
  }

  void tick(ClientTickEvent.Post event) {
    var m = Minecraft.getInstance();
    if (phase == 9 || failed || m.getOverlay() != null) return;
    stageTicks++;
    try {
      switch (phase) {
        case 0 -> {
          if (!(m.screen instanceof TitleScreen)) return;
          m.options.enableVsync().set(false);
          m.options.framerateLimit().set(260);
          m.options.pauseOnLostFocus = false;
          m.options.guiScale().set(3);
          GLFW.glfwSwapInterval(0);
          GLFW.glfwSetWindowSize(m.getWindow().getWindow(), requestedWidth, requestedHeight);
          m.resizeDisplay();
          probeGl();
          startPlan();
          String world = "FrameBench";
          var rules = new GameRules();
          rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(1, null);
          rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
          rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
          rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
          var settings =
              new LevelSettings(
                  world,
                  GameType.CREATIVE,
                  false,
                  Difficulty.PEACEFUL,
                  true,
                  rules,
                  WorldDataConfiguration.DEFAULT);
          m.createWorldOpenFlows()
              .createFreshLevel(
                  world,
                  settings,
                  new WorldOptions(47L, false, false),
                  r ->
                      r.registryOrThrow(Registries.WORLD_PRESET)
                          .getOrThrow(WorldPresets.NORMAL)
                          .createWorldDimensions(),
                  m.screen);
          switchPhase(1);
        }
        case 1 -> {
          if (m.player == null || m.getConnection() == null) return;
          m.setScreen(null);
          m.getConnection().sendCommand("time set noon");
          m.getConnection().sendCommand("weather clear");
          m.player.setYRot(20);
          m.player.setXRot(4);
          m.getConnection().sendCommand("tp @s -4.5 115 -2.5 20 4");
          m.getConnection().sendCommand("gamerule sendCommandFeedback false");
          for (int i = 0; i < 14; i++) {
            String type = (i % 2 == 0 ? "sheep" : "cow");
            m.getConnection()
                .sendCommand(
                    "summon minecraft:"
                        + type
                        + " ~"
                        + (i % 7 - 3) * 2
                        + " ~1 ~"
                        + (6 + i / 2)
                        + " {NoAI:1b,Silent:1b}");
          }
          switchPhase(2);
        }
        case 2 -> {
          if (stageTicks < 260) return;
          note(
              "world seed=47 normal biome="
                  + m.level.getBiome(m.player.blockPosition()).unwrapKey()
                  + " position="
                  + m.player.position()
                  + " renderDistance="
                  + m.options.renderDistance().get()
                  + " simulationDistance="
                  + m.options.simulationDistance().get()
                  + " vsync="
                  + m.options.enableVsync().get()
                  + " fpsLimit="
                  + m.options.framerateLimit().get()
                  + " graphics="
                  + m.options.graphicsMode().get()
                  + " java="
                  + System.getProperty("java.version")
                  + " processors="
                  + Runtime.getRuntime().availableProcessors()
                  + " heap="
                  + Runtime.getRuntime().maxMemory());
          next(m);
        }
        case 4 -> {
          if (System.nanoTime() - phaseTime > 28_000_000_000L)
            throw new AssertionError("not ready in " + current + " screen=" + m.screen);
          if (current.mode.startsWith("gameplay")
              && m.screen instanceof net.minecraft.client.gui.screens.PauseScreen) {
            note("Dismissed native pause screen before gameplay warm-up");
            m.setScreen(null);
            return;
          }
          if (!ready(m)) return;
          switchPhase(5);
        }
        case 5 -> {
          if (stageTicks < 40) return;
          if (!ready(m)) {
            if (current.mode.startsWith("gameplay")
                && m.screen instanceof net.minecraft.client.gui.screens.PauseScreen) {
              note("Dismissed native pause screen before gameplay warm-up");
              m.setScreen(null);
              switchPhase(4);
              return;
            }
            throw new AssertionError("Readiness lost " + current + " screen=" + m.screen);
          }
          describe(m);
          if (shooting()) {
            shutter = field(m.screen, "shutter");
            shutterPhase = shutter.getClass().getDeclaredField("phase");
            shutterPhase.setAccessible(true);
          }
          key = current.w + "x" + current.h + "/" + current.mode;
          switchPhase(6);
        }
        case 6 -> {
          if (chat()) chatTick.invoke(null, m, current.mode, measuredTicks);
          if (shooting() && measuredTicks % 20 == 1 && measuredTicks < 160) {
            if ((boolean) field(m.screen, "capturing"))
              throw new AssertionError("Capture still pending at one-second interval");
            press(m, "Shutter");
            shots++;
          }
          measuredTicks++;
          if (measuredTicks < (shooting() ? 170 : 140)) return;
          key = null;
          last = null;
          if (chat())
            note("coverage " + current + " " + chatEvidence.invoke(null, m, current.mode));
          if (shooting()) {
            long actual =
                samples.stream()
                    .filter(
                        r ->
                            r.key.equals(current.w + "x" + current.h + "/" + current.mode)
                                && r.exposure)
                    .count();
            if (actual != 8 || !"Photo saved".equals(field(m.screen, "status")))
              throw new AssertionError(
                  "Shutter " + actual + "/" + shots + " " + field(m.screen, "status"));
            note("verified exposures=" + actual + " saves completed " + current);
          }
          checkpoint(m);
          next(m);
        }
      }
    } catch (Throwable ex) {
      failed = true;
      key = null;
      ex.printStackTrace();
      try {
        Files.writeString(m.gameDirectory.toPath().resolve("result.txt"), "FAIL " + ex);
        Files.write(m.gameDirectory.toPath().resolve("evidence.txt"), proof);
      } catch (Exception ignored) {
      }
      m.stop();
    }
  }
}
