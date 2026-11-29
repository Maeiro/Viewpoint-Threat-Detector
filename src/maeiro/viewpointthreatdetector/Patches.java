package maeiro.viewpointthreatdetector;

import me.zed_0xff.zombie_buddy.Patch;

public final class Patches {
    private Patches() {
    }

    @Patch(className = "zombie.gameStates.MainScreenState", methodName = "enter", warmUp = true)
    public static class LoadClientLuaAtMainScreen {
        @Patch.OnExit
        public static void exit() {
            ClientLuaBootstrap.beginLoadCycle();
        }
    }

    @Patch(className = "zombie.gameStates.IngameState", methodName = "enter", warmUp = true)
    public static class LoadClientLuaOnWorldEnter {
        @Patch.OnExit
        public static void exit() {
            ClientLuaBootstrap.beginLoadCycle();
        }
    }

    @Patch(className = "zombie.gameStates.IngameState", methodName = "update", warmUp = true)
    public static class RetryClientLuaLoadInWorld {
        @Patch.OnExit
        public static void exit() {
            ClientLuaBootstrap.retryIfPending();
        }
    }
}
