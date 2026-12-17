package com.mukuyujuniorschool.portal;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class OfflineActorTransactionGuardTest {
    @Test
    public void staleSyncResultCannotOverwriteAWorkspaceAfterAnAccountSwitch() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "offline_actor_sync_guard_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            AuthorizedWorkspaceEntity actorA = workspace("actor-A", new byte[]{1, 2, 3});
            AuthorizedWorkspaceEntity actorB = workspace("actor-B", new byte[]{4, 5, 6});
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(actorA));
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(actorB));

            boolean committed = dao.saveSyncResultForActor(new byte[]{9, 8, 7}, "2026-12-01T00:00:00Z",
                "actor-A", Collections.emptyList(), Collections.emptyList(), actorA);

            assertFalse(committed);
            AuthorizedWorkspaceEntity persisted = dao.getAuthorizedWorkspace();
            assertEquals("actor-B", persisted.actorHash);
            assertArrayEquals(new byte[]{4, 5, 6}, persisted.payloadCipher);
            assertNull(dao.getState());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void accountSwitchIsRejectedWhenAnOfflineEditIsPending() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "offline_actor_pending_switch_guard_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            AuthorizedWorkspaceEntity actorA = workspace("actor-A", new byte[]{1, 2, 3});
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(actorA));
            dao.saveOperation(new OfflinePendingOperationEntity(0, new byte[]{11, 12}, "pending", "2026-12-01T00:00:00Z"));

            assertFalse(dao.saveWorkspaceWithoutSwitchingPendingEdits(workspace("actor-B", new byte[]{4, 5, 6})));
            assertEquals("actor-A", dao.getAuthorizedWorkspace().actorHash);
            assertEquals(1, dao.countOperations());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void tokenWriteIsRejectedAtomicallyForAnotherActorWithPendingEdits() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "offline_actor_token_guard_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(workspace("actor-A", new byte[]{1, 2, 3})));
            dao.saveOperation(new OfflinePendingOperationEntity(0, new byte[]{11, 12}, "pending", "2026-12-01T00:00:00Z"));

            assertFalse(dao.saveTokenCipherForActor(new byte[]{9, 8, 7}, "actor-B"));
            assertNull(dao.getState());
            assertEquals("actor-A", dao.getAuthorizedWorkspace().actorHash);
            assertEquals(1, dao.countOperations());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void staleSnapshotRestoreCannotReplaceTheNewActorsSnapshot() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "offline_actor_restore_guard_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(workspace("actor-A", new byte[]{1})));
            assertTrue(dao.saveSnapshotForActor(new byte[]{10}, "2026-12-01T00:00:00Z", "actor-A"));
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(workspace("actor-B", new byte[]{2})));
            assertTrue(dao.saveSnapshotForActor(new byte[]{20}, "2026-12-02T00:00:00Z", "actor-B"));

            assertFalse(dao.saveSnapshotForActor(new byte[]{99}, "2026-12-03T00:00:00Z", "actor-A"));
            OfflineStateEntity persisted = dao.getState();
            assertEquals("actor-B", persisted.snapshotActorHash);
            assertArrayEquals(new byte[]{20}, persisted.snapshotCipher);
            assertEquals("2026-12-02T00:00:00Z", persisted.savedAt);
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    private static AuthorizedWorkspaceEntity workspace(String actorHash, byte[] payload) {
        return new AuthorizedWorkspaceEntity(1, actorHash, payload, "2026-12-01T00:00:00Z");
    }
}
