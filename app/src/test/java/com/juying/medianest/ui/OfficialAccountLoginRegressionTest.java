package com.juying.medianest.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class OfficialAccountLoginRegressionTest {
    @Test
    public void accountServerAndLoginActivitiesUseTheSelectedContentTheme() throws Exception {
        String manifest = source("app/src/main/AndroidManifest.xml");
        String[] activities = {
                "OfficialAccountActivity", "OfficialScanDeviceActivity",
                "OfficialAddServerActivity", "OfficialLoginActivity"
        };
        for (String activity : activities) {
            int name = manifest.indexOf("android:name=\"com.juying.medianest.ui." + activity + "\"");
            assertTrue(activity, name >= 0);
            int start = manifest.lastIndexOf("<activity", name);
            int end = manifest.indexOf('>', name);
            String tag = manifest.substring(start, end);
            assertFalse(activity + " must not pin the dark theme", tag.contains("android:theme="));
        }
    }

    @Test
    public void loginKeepsTheRequiredFocusChainAndJellyfinAdvancedExclusion() throws Exception {
        String login = login();
        String build = method(login, "private View build()");
        String[] chain = {
                "etUser.setNextFocusDownId(etPass.getId());",
                "etPass.setNextFocusDownId(eye.getId());",
                "eye.setNextFocusDownId(btnLogin.getId());",
                "btnLogin.setNextFocusDownId(btnAdvanced.getId());"
        };
        int previous = -1;
        for (String link : chain) {
            int current = build.indexOf(link);
            assertTrue(link, current > previous);
            previous = current;
        }

        String create = method(login, "protected void onCreate(");
        String jellyfin = create.substring(create.indexOf("if (\"JELLYFIN\""));
        assertTrue(jellyfin.contains("btnAdvanced.setFocusable(false);"));
        assertTrue(jellyfin.contains("btnAdvanced.setClickable(false);"));
        assertTrue(jellyfin.contains("btnLogin.setNextFocusDownId(btnLogin.getId());"));
        assertTrue(jellyfin.contains("advancedPanel.setVisibility(View.GONE);"));
    }

    @Test
    public void accountCardsKeepAddUserFirstAndPreserveRepositoryOrder() throws Exception {
        String account = account();
        String build = method(account, "private View build()");
        int addUser = build.indexOf("cards.add(addAddUserCard(grid, 0));");
        int repositoryLoop = build.indexOf("for (int i = 0; i < accounts.size(); i++)");
        int accountCard = build.indexOf("cards.add(addAccountCard(grid, accounts.get(i), i + 1));");
        assertTrue(addUser >= 0);
        assertTrue(repositoryLoop > addUser);
        assertTrue(accountCard > repositoryLoop);

        String card = method(account, "private View addAccountCard(");
        assertTrue(card.contains("name.setText(account.username);"));
        assertTrue(card.contains("state.setText(current ? R.string.current_account"
                + " : R.string.switch_to_account);"));
        assertTrue(card.contains("card.setSelected(isCurrent(account));"));
    }

    @Test
    public void accountSwitchAndLogoutSaveBeforeClearingTheTask() throws Exception {
        String account = account();
        for (String signature : new String[] {
                "private void logout()", "private void switchTo("}) {
            String navigation = method(account, signature);
            int save = navigation.indexOf("store.save(bundle);");
            int start = navigation.indexOf("startActivity(i);");
            int finish = navigation.indexOf("finish();");
            assertTrue(signature + " must persist first", save >= 0 && save < start);
            assertTrue(signature + " must clear the task", navigation.contains(
                    "Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK"));
            assertTrue(signature + " must finish after navigation", finish > start);
        }
    }

    @Test
    public void actionBarUpFinishesBothScreensAndDelegatesOtherMenuItems() throws Exception {
        for (String source : new String[] {login(), account()}) {
            String handler = method(source, "public boolean onOptionsItemSelected(");
            assertTrue(handler.contains("item.getItemId() == android.R.id.home"));
            int home = handler.indexOf("item.getItemId() == android.R.id.home");
            int finish = handler.indexOf("finish();");
            int consume = handler.indexOf("return true;");
            assertTrue(home >= 0 && finish > home && consume > finish);
            assertTrue(handler.contains("return super.onOptionsItemSelected(item);"));
        }
    }

    private static String login() throws Exception {
        return source("app/src/main/java/com/juying/medianest/ui/OfficialLoginActivity.java");
    }

    private static String account() throws Exception {
        return source("app/src/main/java/com/juying/medianest/ui/OfficialAccountActivity.java");
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(projectRoot().resolve(path)), StandardCharsets.UTF_8);
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        int body = source.indexOf('{', start);
        int depth = 0;
        for (int i = body; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        throw new AssertionError("Unclosed method: " + signature);
    }

    private static Path projectRoot() {
        Path root = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle"))) {
            root = root.getParent();
        }
        if (root == null) {
            throw new AssertionError("settings.gradle not found");
        }
        return root;
    }
}
