package socialmedia_account_management_system;

import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.Function;

/**
 * Social Media Account Management System
 * Data Structures course project (BSSE 3rd Semester)
 * Made by: Huzaifa Shakir & Bilal Amin
 *
 * Data structures used:
 *   Array        -> followers (fixed capacity of 100)
 *   Linked list  -> posts and the activity history
 *   Queue        -> pending message / follow requests (FIFO)
 *   Stack        -> undo history (LIFO)
 *
 * Every profile is stored in its own file inside the "sm_data" folder, together with its
 * posts, followers, request queue, processed requests and the full activity history.
 */
public class SocialMedia_Account_Management_System extends JFrame {
    private static final File DATA_DIR = new File("sm_data");
    private static final File LEGACY_FILE = new File("social_media_state.txt");

    private final AppPanel app;

    public SocialMedia_Account_Management_System(ProfileStore store, SocialMediaManager manager) {
        super("Social Media Account Management System");
        app = new AppPanel(store, manager);
        setContentPane(app);
        setSize(1180, 740);
        setMinimumSize(new Dimension(980, 640));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                app.saveNow();
            }
        });
    }

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (Exception ignored) {
                // fall back to the default look and feel
            }
            ProfileStore store = new ProfileStore(DATA_DIR);
            store.migrateLegacy(LEGACY_FILE);
            SocialMediaManager manager = ProfileChooser.choose(null, store, null);
            if (manager == null) {
                System.exit(0);
                return;
            }
            new SocialMedia_Account_Management_System(store, manager).setVisible(true);
        });
    }
}

/* ======================================================================================
 *  MODEL
 * ==================================================================================== */

enum ActionType {
    ADD_POST, DELETE_POST, ADD_FOLLOWER, REMOVE_FOLLOWER, ENQUEUE_REQUEST, PROCESS_REQUEST, UPDATE_PROFILE
}

enum RequestType {
    FOLLOW, MESSAGE
}

enum ActivityKind {
    SYSTEM, PROFILE, POST, FOLLOWER, REQUEST, UNDO
}

final class Result {
    final boolean ok;
    final String message;

    Result(boolean ok, String message) {
        this.ok = ok;
        this.message = message;
    }

    static Result ok(String message) {
        return new Result(true, message);
    }

    static Result fail(String message) {
        return new Result(false, message);
    }
}

class UserProfile {
    private String displayName;
    private String username;
    private String bio;
    private long createdAt;

    UserProfile(String displayName, String username, String bio, long createdAt) {
        this.displayName = displayName;
        this.username = username;
        this.bio = bio;
        this.createdAt = createdAt;
    }

    String getDisplayName() {
        return displayName;
    }

    String getUsername() {
        return username;
    }

    String getBio() {
        return bio;
    }

    long getCreatedAt() {
        return createdAt;
    }

    void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    void update(String displayName, String username, String bio) {
        this.displayName = displayName;
        this.username = username;
        this.bio = bio;
    }
}

class Post {
    private final int id;
    private final String content;
    private final long createdAt;

    Post(int id, String content, long createdAt) {
        this.id = id;
        this.content = content;
        this.createdAt = createdAt;
    }

    int getId() {
        return id;
    }

    String getContent() {
        return content;
    }

    long getCreatedAt() {
        return createdAt;
    }
}

class Follower {
    private final String handle;
    private final long since;

    Follower(String handle, long since) {
        this.handle = handle;
        this.since = since;
    }

    String getHandle() {
        return handle;
    }

    long getSince() {
        return since;
    }
}

class Request {
    private final int id;
    private final String sender;
    private final RequestType type;
    private final String detail;
    private final long createdAt;
    private long processedAt;

    Request(int id, String sender, RequestType type, String detail, long createdAt) {
        this.id = id;
        this.sender = sender;
        this.type = type;
        this.detail = detail;
        this.createdAt = createdAt;
    }

    int getId() {
        return id;
    }

    String getSender() {
        return sender;
    }

    RequestType getType() {
        return type;
    }

    String getDetail() {
        return detail;
    }

    long getCreatedAt() {
        return createdAt;
    }

    long getProcessedAt() {
        return processedAt;
    }

    void setProcessedAt(long processedAt) {
        this.processedAt = processedAt;
    }
}

class ActivityEntry {
    private final long timestamp;
    private final ActivityKind kind;
    private final String text;

    ActivityEntry(long timestamp, ActivityKind kind, String text) {
        this.timestamp = timestamp;
        this.kind = kind;
        this.text = text;
    }

    long getTimestamp() {
        return timestamp;
    }

    ActivityKind getKind() {
        return kind;
    }

    String getText() {
        return text;
    }
}

/** One entry of the undo stack: enough information to reverse a single action. */
class ActionRecord {
    final ActionType type;
    final String label;
    Post post;
    int index = -1;
    Follower follower;
    Request request;
    String oldDisplay;
    String oldUser;
    String oldBio;

    ActionRecord(ActionType type, String label) {
        this.type = type;
        this.label = label;
    }
}

/* ======================================================================================
 *  DATA STRUCTURES (hand written, as required by the course)
 * ==================================================================================== */

/** Singly linked list of posts (with a tail pointer so adding at the end is O(1)). */
class PostLinkedList {
    private static class Node {
        final Post data;
        Node next;

        Node(Post data) {
            this.data = data;
        }
    }

    private Node head;
    private Node tail;
    private int size;

    int size() {
        return size;
    }

    void add(Post post) {
        Node node = new Node(post);
        if (head == null) {
            head = tail = node;
        } else {
            tail.next = node;
            tail = node;
        }
        size++;
    }

    /** Inserts a post at a position (used by undo to restore a deleted post where it was). */
    void insertAt(int index, Post post) {
        if (index >= size) {
            add(post);
            return;
        }
        Node node = new Node(post);
        if (index <= 0) {
            node.next = head;
            head = node;
            if (tail == null) {
                tail = node;
            }
        } else {
            Node prev = head;
            for (int i = 0; i < index - 1; i++) {
                prev = prev.next;
            }
            node.next = prev.next;
            prev.next = node;
        }
        size++;
    }

    int indexOfId(int id) {
        int i = 0;
        for (Node cur = head; cur != null; cur = cur.next, i++) {
            if (cur.data.getId() == id) {
                return i;
            }
        }
        return -1;
    }

    Post deleteById(int id) {
        Node prev = null;
        Node cur = head;
        while (cur != null) {
            if (cur.data.getId() == id) {
                if (prev == null) {
                    head = cur.next;
                } else {
                    prev.next = cur.next;
                }
                if (cur == tail) {
                    tail = prev;
                }
                size--;
                return cur.data;
            }
            prev = cur;
            cur = cur.next;
        }
        return null;
    }

    List<Post> toList() {
        List<Post> list = new ArrayList<>();
        for (Node cur = head; cur != null; cur = cur.next) {
            list.add(cur.data);
        }
        return list;
    }

    /** Matches a post ID (optionally written as #12) or any text inside the post. */
    List<Post> search(String query) {
        String q = query.trim();
        if (q.startsWith("#")) {
            q = q.substring(1);
        }
        String lower = q.toLowerCase();
        List<Post> hits = new ArrayList<>();
        for (Node cur = head; cur != null; cur = cur.next) {
            if (String.valueOf(cur.data.getId()).equals(q)
                    || cur.data.getContent().toLowerCase().contains(lower)) {
                hits.add(cur.data);
            }
        }
        return hits;
    }
}

/** FIFO queue of pending requests, implemented with linked nodes. */
class RequestQueue {
    private static class Node {
        final Request data;
        Node next;

        Node(Request data) {
            this.data = data;
        }
    }

    private Node front;
    private Node rear;
    private int size;

    int size() {
        return size;
    }

    void enqueue(Request req) {
        Node node = new Node(req);
        if (rear == null) {
            front = rear = node;
        } else {
            rear.next = node;
            rear = node;
        }
        size++;
    }

    Request dequeue() {
        if (front == null) {
            return null;
        }
        Request req = front.data;
        front = front.next;
        if (front == null) {
            rear = null;
        }
        size--;
        return req;
    }

    /** Puts a request back at the front (used when undoing "process request"). */
    void enqueueFront(Request req) {
        Node node = new Node(req);
        node.next = front;
        front = node;
        if (rear == null) {
            rear = node;
        }
        size++;
    }

    /** Removes a specific request (used when undoing "queue request"). */
    Request removeById(int id) {
        Node prev = null;
        Node cur = front;
        while (cur != null) {
            if (cur.data.getId() == id) {
                if (prev == null) {
                    front = cur.next;
                } else {
                    prev.next = cur.next;
                }
                if (cur == rear) {
                    rear = prev;
                }
                size--;
                return cur.data;
            }
            prev = cur;
            cur = cur.next;
        }
        return null;
    }

    List<Request> toList() {
        List<Request> list = new ArrayList<>();
        for (Node cur = front; cur != null; cur = cur.next) {
            list.add(cur.data);
        }
        return list;
    }
}

/** LIFO stack that remembers recent actions so they can be undone. */
class ActionStack {
    private static class Node {
        final ActionRecord data;
        Node next;

        Node(ActionRecord data) {
            this.data = data;
        }
    }

    private Node top;
    private int size;

    void push(ActionRecord record) {
        Node node = new Node(record);
        node.next = top;
        top = node;
        size++;
    }

    ActionRecord pop() {
        if (top == null) {
            return null;
        }
        ActionRecord record = top.data;
        top = top.next;
        size--;
        return record;
    }

    ActionRecord peek() {
        return top == null ? null : top.data;
    }

    int size() {
        return size;
    }
}

/** Linked list that stores the activity history (oldest entries are dropped past a limit). */
class ActivityLog {
    private static class Node {
        final ActivityEntry data;
        Node next;

        Node(ActivityEntry data) {
            this.data = data;
        }
    }

    private final int capacity;
    private Node head;
    private Node tail;
    private int size;

    ActivityLog(int capacity) {
        this.capacity = capacity;
    }

    int size() {
        return size;
    }

    void add(ActivityEntry entry) {
        Node node = new Node(entry);
        if (head == null) {
            head = tail = node;
        } else {
            tail.next = node;
            tail = node;
        }
        size++;
        while (size > capacity) {
            head = head.next;
            size--;
        }
    }

    void clear() {
        head = tail = null;
        size = 0;
    }

    List<ActivityEntry> toList() {
        List<ActivityEntry> list = new ArrayList<>();
        for (Node cur = head; cur != null; cur = cur.next) {
            list.add(cur.data);
        }
        return list;
    }
}

/* ======================================================================================
 *  MANAGER (all business rules and persistence for ONE profile)
 * ==================================================================================== */

class SocialMediaManager {
    static final int FOLLOWER_CAPACITY = 100;
    static final int MAX_ACTIVITY = 500;
    private static final int MAX_PROCESSED = 200;
    private static final Set<String> RESERVED_HANDLES = Set.of(
            "admin", "administrator", "support", "help", "moderator", "system"
    );

    private File file;
    private final UserProfile profile;
    private final PostLinkedList posts = new PostLinkedList();
    private final Follower[] followers = new Follower[FOLLOWER_CAPACITY];
    private int followerCount = 0;
    private final RequestQueue requests = new RequestQueue();
    private final List<Request> processed = new ArrayList<>();
    private final ActivityLog activity = new ActivityLog(MAX_ACTIVITY);
    private final ActionStack undoStack = new ActionStack();
    private int nextPostId = 1;
    private int nextRequestId = 1;
    private int loadWarnings = 0;
    private String lastSaveError;

    /** Creates a brand new profile (not saved until save() is called). */
    SocialMediaManager(File file, String displayName, String username, String bio) {
        this.file = file;
        this.profile = new UserProfile(displayName.trim(), normalizeHandle(username),
                bio == null ? "" : bio.trim(), System.currentTimeMillis());
        activity.add(new ActivityEntry(System.currentTimeMillis(), ActivityKind.SYSTEM, "Profile created"));
    }

    private SocialMediaManager(File file) {
        this.file = file;
        this.profile = new UserProfile("", "", "", System.currentTimeMillis());
    }

    /* ---------------------------------- validation ---------------------------------- */

    static String validateDisplayName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "Display name is required.";
        }
        String name = raw.trim();
        if (name.length() > 50 || hasControlChars(name)) {
            return "Display name must be 1-50 characters with no control characters.";
        }
        return null;
    }

    static String validateHandle(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "Username is required.";
        }
        String h = normalizeHandle(raw);
        if (h.length() < 1 || h.length() > 30) {
            return "Username must be 1-30 characters.";
        }
        if (!h.matches("[a-z0-9._]+")) {
            return "Username can only use letters, numbers, dots and underscores.";
        }
        if (h.startsWith(".") || h.endsWith(".") || h.contains("..")) {
            return "Username cannot start/end with a dot or contain '..'.";
        }
        if (RESERVED_HANDLES.contains(h)) {
            return "That username is reserved.";
        }
        return null;
    }

    static String normalizeHandle(String raw) {
        String h = raw.trim().toLowerCase();
        return h.startsWith("@") ? h.substring(1) : h;
    }

    static String validateBio(String raw) {
        if (raw == null) {
            return null;
        }
        String b = raw.trim();
        if (b.length() > 150 || hasControlChars(b)) {
            return "Bio must be 150 characters or fewer with no control characters.";
        }
        return null;
    }

    static String validatePostContent(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "A post cannot be empty.";
        }
        String text = raw.trim();
        if (text.length() > 280 || hasControlChars(text)) {
            return "A post must be 280 characters or fewer with no control characters.";
        }
        return null;
    }

    static String validateRequestDetail(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "Request detail cannot be empty.";
        }
        String text = raw.trim();
        if (text.length() > 280 || hasControlChars(text)) {
            return "Request detail must be 280 characters or fewer.";
        }
        return null;
    }

    private static boolean hasControlChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isISOControl(c) && c != '\n' && c != '\t') {
                return true;
            }
        }
        return false;
    }

    private static String shorten(String s, int max) {
        String one = s.replace('\n', ' ');
        return one.length() <= max ? one : one.substring(0, max - 3) + "...";
    }

    /* ---------------------------------- profile ---------------------------------- */

    String getProfileDisplayName() {
        return profile.getDisplayName();
    }

    String getProfileUsername() {
        return profile.getUsername();
    }

    String getProfileBio() {
        return profile.getBio();
    }

    long getCreatedAt() {
        return profile.getCreatedAt();
    }

    File getFile() {
        return file;
    }

    int getLoadWarnings() {
        return loadWarnings;
    }

    String getLastSaveError() {
        return lastSaveError;
    }

    /** Returns an error message, or null when the profile was updated. */
    String updateProfile(String displayName, String username, String bio) {
        String err = validateDisplayName(displayName);
        if (err != null) return err;
        err = validateHandle(username);
        if (err != null) return err;
        err = validateBio(bio);
        if (err != null) return err;

        String newDisplay = displayName.trim();
        String newUser = normalizeHandle(username);
        String newBio = bio == null ? "" : bio.trim();
        if (newDisplay.equals(profile.getDisplayName()) && newUser.equals(profile.getUsername())
                && newBio.equals(profile.getBio())) {
            return "Nothing was changed.";
        }

        ActionRecord rec = new ActionRecord(ActionType.UPDATE_PROFILE, "the profile update");
        rec.oldDisplay = profile.getDisplayName();
        rec.oldUser = profile.getUsername();
        rec.oldBio = profile.getBio();

        err = applyProfile(newDisplay, newUser, newBio);
        if (err != null) return err;
        undoStack.push(rec);
        commit(ActivityKind.PROFILE, "Updated profile details");
        return null;
    }

    /** Applies new profile values, moving the storage file when the username changes. */
    private String applyProfile(String display, String user, String bio) {
        File oldFile = file;
        File newFile = file;
        if (!user.equals(profile.getUsername())) {
            File dir = file.getAbsoluteFile().getParentFile();
            newFile = new File(dir, ProfileStore.fileName(user));
            if (newFile.exists()) {
                return "That username already belongs to another saved profile.";
            }
        }
        profile.update(display, user, bio);
        if (!newFile.equals(oldFile)) {
            file = newFile;
            if (save() == null) {
                oldFile.delete();
            }
        }
        return null;
    }

    /* ---------------------------------- posts ---------------------------------- */

    int getPostCount() {
        return posts.size();
    }

    List<Post> getPosts() {
        return posts.toList();
    }

    List<Post> searchPosts(String query) {
        return posts.search(query);
    }

    /** Returns an error message, or null when the post was added. */
    String addPost(String content) {
        String err = validatePostContent(content);
        if (err != null) return err;

        Post post = new Post(nextPostId++, content.trim(), System.currentTimeMillis());
        posts.add(post);
        ActionRecord rec = new ActionRecord(ActionType.ADD_POST, "publishing post #" + post.getId());
        rec.post = post;
        undoStack.push(rec);
        commit(ActivityKind.POST, "Published post #" + post.getId() + ": \"" + shorten(post.getContent(), 48) + "\"");
        return null;
    }

    boolean deletePost(int id) {
        int index = posts.indexOfId(id);
        Post removed = posts.deleteById(id);
        if (removed == null) {
            return false;
        }
        ActionRecord rec = new ActionRecord(ActionType.DELETE_POST, "deleting post #" + id);
        rec.post = removed;
        rec.index = index;
        undoStack.push(rec);
        commit(ActivityKind.POST, "Deleted post #" + id);
        return true;
    }

    /* ---------------------------------- followers (array) ---------------------------------- */

    int getFollowerCount() {
        return followerCount;
    }

    List<Follower> getFollowers() {
        List<Follower> list = new ArrayList<>();
        for (int i = 0; i < followerCount; i++) {
            list.add(followers[i]);
        }
        return list;
    }

    /** Linear search through the array. */
    List<Follower> searchFollowers(String query) {
        String q = normalizeHandle(query);
        List<Follower> hits = new ArrayList<>();
        for (int i = 0; i < followerCount; i++) {
            if (followers[i].getHandle().contains(q)) {
                hits.add(followers[i]);
            }
        }
        return hits;
    }

    int indexOfFollower(String handle) {
        for (int i = 0; i < followerCount; i++) {
            if (followers[i].getHandle().equalsIgnoreCase(handle)) {
                return i;
            }
        }
        return -1;
    }

    private void insertFollowerAt(int index, Follower f) {
        for (int i = followerCount; i > index; i--) {
            followers[i] = followers[i - 1];
        }
        followers[index] = f;
        followerCount++;
    }

    private Follower removeFollowerAt(int index) {
        Follower removed = followers[index];
        for (int i = index; i < followerCount - 1; i++) {
            followers[i] = followers[i + 1];
        }
        followers[--followerCount] = null;
        return removed;
    }

    Result addFollower(String rawHandle) {
        String err = validateHandle(rawHandle);
        if (err != null) return Result.fail(err);
        String handle = normalizeHandle(rawHandle);
        if (handle.equals(profile.getUsername())) {
            return Result.fail("You cannot add yourself as a follower.");
        }
        if (followerCount >= followers.length) {
            return Result.fail("The follower array is full (" + FOLLOWER_CAPACITY + " slots).");
        }
        if (indexOfFollower(handle) >= 0) {
            return Result.fail("@" + handle + " is already a follower.");
        }
        Follower f = new Follower(handle, System.currentTimeMillis());
        insertFollowerAt(followerCount, f);
        ActionRecord rec = new ActionRecord(ActionType.ADD_FOLLOWER, "adding follower @" + handle);
        rec.follower = f;
        undoStack.push(rec);
        commit(ActivityKind.FOLLOWER, "Added follower @" + handle);
        return Result.ok("Added follower @" + handle + ".");
    }

    Result removeFollower(String rawHandle) {
        String handle = normalizeHandle(rawHandle);
        int index = indexOfFollower(handle);
        if (index < 0) {
            return Result.fail("@" + handle + " is not in the follower list.");
        }
        Follower removed = removeFollowerAt(index);
        ActionRecord rec = new ActionRecord(ActionType.REMOVE_FOLLOWER, "removing follower @" + handle);
        rec.follower = removed;
        rec.index = index;
        undoStack.push(rec);
        commit(ActivityKind.FOLLOWER, "Removed follower @" + handle);
        return Result.ok("Removed follower @" + handle + ".");
    }

    /* ---------------------------------- requests (queue) ---------------------------------- */

    int getPendingCount() {
        return requests.size();
    }

    List<Request> getPending() {
        return requests.toList();
    }

    /** Processed requests, oldest first. */
    List<Request> getProcessed() {
        return new ArrayList<>(processed);
    }

    /** Returns an error message, or null when the request was queued. */
    String addRequest(String sender, RequestType type, String detail) {
        String err = validateHandle(sender);
        if (err != null) return err;
        err = validateRequestDetail(detail);
        if (err != null) return err;

        Request req = new Request(nextRequestId++, normalizeHandle(sender), type, detail.trim(),
                System.currentTimeMillis());
        requests.enqueue(req);
        ActionRecord rec = new ActionRecord(ActionType.ENQUEUE_REQUEST, "queueing request #" + req.getId());
        rec.request = req;
        undoStack.push(rec);
        commit(ActivityKind.REQUEST, "Queued " + type + " request #" + req.getId() + " from @" + req.getSender());
        return null;
    }

    /** Takes the request at the front of the queue. A FOLLOW request adds the sender as a follower. */
    Result processNextRequest() {
        Request req = requests.dequeue();
        if (req == null) {
            return Result.fail("There are no pending requests.");
        }
        req.setProcessedAt(System.currentTimeMillis());
        processed.add(req);
        if (processed.size() > MAX_PROCESSED) {
            processed.remove(0);
        }

        Follower added = null;
        String extra = "";
        if (req.getType() == RequestType.FOLLOW) {
            if (indexOfFollower(req.getSender()) >= 0) {
                extra = " (already a follower)";
            } else if (followerCount >= followers.length) {
                extra = " (follower list is full, not added)";
            } else {
                added = new Follower(req.getSender(), System.currentTimeMillis());
                insertFollowerAt(followerCount, added);
                extra = " and added @" + req.getSender() + " as a follower";
            }
        }
        ActionRecord rec = new ActionRecord(ActionType.PROCESS_REQUEST, "processing request #" + req.getId());
        rec.request = req;
        rec.follower = added;
        undoStack.push(rec);

        String text = "Processed " + req.getType() + " request #" + req.getId() + " from @" + req.getSender() + extra;
        commit(ActivityKind.REQUEST, text);
        return Result.ok(text + ".");
    }

    /* ---------------------------------- undo (stack) ---------------------------------- */

    boolean canUndo() {
        return undoStack.size() > 0;
    }

    String peekUndoLabel() {
        ActionRecord top = undoStack.peek();
        return top == null ? null : top.label;
    }

    Result undo() {
        ActionRecord last = undoStack.pop();
        if (last == null) {
            return Result.fail("Nothing to undo.");
        }
        switch (last.type) {
            case ADD_POST:
                posts.deleteById(last.post.getId());
                if (last.post.getId() == nextPostId - 1) {
                    nextPostId--;
                }
                break;
            case DELETE_POST:
                posts.insertAt(last.index, last.post);
                break;
            case ADD_FOLLOWER: {
                int i = indexOfFollower(last.follower.getHandle());
                if (i >= 0) {
                    removeFollowerAt(i);
                }
                break;
            }
            case REMOVE_FOLLOWER:
                if (followerCount >= followers.length) {
                    undoStack.push(last);
                    return Result.fail("Cannot undo: the follower array is full.");
                }
                insertFollowerAt(Math.min(last.index, followerCount), last.follower);
                break;
            case ENQUEUE_REQUEST:
                requests.removeById(last.request.getId());
                if (last.request.getId() == nextRequestId - 1) {
                    nextRequestId--;
                }
                break;
            case PROCESS_REQUEST:
                if (last.follower != null) {
                    int i = indexOfFollower(last.follower.getHandle());
                    if (i >= 0) {
                        removeFollowerAt(i);
                    }
                }
                processed.remove(last.request);
                last.request.setProcessedAt(0);
                requests.enqueueFront(last.request);
                break;
            case UPDATE_PROFILE: {
                String err = applyProfile(last.oldDisplay, last.oldUser, last.oldBio);
                if (err != null) {
                    undoStack.push(last);
                    return Result.fail("Cannot undo: " + err);
                }
                break;
            }
            default:
                return Result.fail("Nothing to undo.");
        }
        commit(ActivityKind.UNDO, "Undid " + last.label);
        return Result.ok("Undid " + last.label + ".");
    }

    /* ---------------------------------- activity ---------------------------------- */

    List<ActivityEntry> getActivity() {
        return activity.toList();
    }

    int getActivityCount() {
        return activity.size();
    }

    void logSessionStart() {
        commit(ActivityKind.SYSTEM, "Opened profile");
    }

    void addSystemNote(String text) {
        activity.add(new ActivityEntry(System.currentTimeMillis(), ActivityKind.SYSTEM, text));
    }

    void clearActivity() {
        activity.clear();
        commit(ActivityKind.SYSTEM, "Activity history cleared");
    }

    private void commit(ActivityKind kind, String text) {
        activity.add(new ActivityEntry(System.currentTimeMillis(), kind, text));
        save();
    }

    void relocate(File newFile) {
        this.file = newFile;
    }

    /* ---------------------------------- persistence ---------------------------------- */

    /** Writes the whole profile to its file. Returns an error message, or null on success. */
    synchronized String save() {
        File tmp = new File(file.getPath() + ".tmp");
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try (PrintWriter out = new PrintWriter(new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
                out.println("VERSION|2");
                out.println("PROFILE|" + escape(profile.getDisplayName()) + "|" + escape(profile.getUsername())
                        + "|" + escape(profile.getBio()) + "|" + profile.getCreatedAt());
                out.println("COUNTERS|" + nextPostId + "|" + nextRequestId);
                for (Post p : posts.toList()) {
                    out.println("POST|" + p.getId() + "|" + p.getCreatedAt() + "|" + escape(p.getContent()));
                }
                for (int i = 0; i < followerCount; i++) {
                    out.println("FOLLOWER|" + escape(followers[i].getHandle()) + "|" + followers[i].getSince());
                }
                for (Request r : requests.toList()) {
                    out.println("REQUEST|" + r.getId() + "|" + escape(r.getSender()) + "|" + r.getType().name()
                            + "|" + escape(r.getDetail()) + "|" + r.getCreatedAt());
                }
                for (Request r : processed) {
                    out.println("PROCESSED|" + r.getId() + "|" + escape(r.getSender()) + "|" + r.getType().name()
                            + "|" + escape(r.getDetail()) + "|" + r.getCreatedAt() + "|" + r.getProcessedAt());
                }
                for (ActivityEntry a : activity.toList()) {
                    out.println("ACTIVITY|" + a.getTimestamp() + "|" + a.getKind().name() + "|" + escape(a.getText()));
                }
                if (out.checkError()) {
                    throw new IOException("the file could not be written");
                }
            }
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            // Keep the .smp file as a local backup, and store the same profile in MySQL.
            String dbError = Database.saveProfile(file, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            if (dbError != null) {
                lastSaveError = dbError;
                return dbError;
            }
            lastSaveError = null;
            return null;
        } catch (IOException ex) {
            lastSaveError = "Save failed: " + ex.getMessage();
            return lastSaveError;
        }
    }

    /** Reads a profile file (also understands the older single-profile format). */
    static SocialMediaManager load(File file) throws IOException {
        SocialMediaManager m = new SocialMediaManager(file);
        boolean sawProfile = false;
        String databaseSnapshot = Database.loadProfile(file);
        BufferedReader reader = databaseSnapshot != null
                ? new BufferedReader(new StringReader(databaseSnapshot))
                : new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
        try (BufferedReader in = reader) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                try {
                    if (m.parseLine(line)) {
                        sawProfile = true;
                    }
                } catch (RuntimeException ex) {
                    m.loadWarnings++;
                }
            }
        }
        if (!sawProfile) {
            throw new IOException("this file does not contain a valid profile");
        }
        return m;
    }

    /** Parses one line. Returns true when the line was the PROFILE line. */
    private boolean parseLine(String line) {
        String[] p = line.split("\\|", -1);
        switch (p[0]) {
            case "VERSION":
                return false;
            case "PROFILE": {
                if (p.length < 4) throw new IllegalArgumentException();
                profile.update(unescape(p[1]), unescape(p[2]), unescape(p[3]));
                if (p.length >= 5) {
                    profile.setCreatedAt(Long.parseLong(p[4]));
                }
                return true;
            }
            case "COUNTERS":
                if (p.length < 3) throw new IllegalArgumentException();
                nextPostId = Math.max(nextPostId, Integer.parseInt(p[1]));
                nextRequestId = Math.max(nextRequestId, Integer.parseInt(p[2]));
                return false;
            case "POST": {
                int id;
                long when = 0;
                String content;
                if (p.length >= 4) {
                    id = Integer.parseInt(p[1]);
                    when = Long.parseLong(p[2]);
                    content = unescape(p[3]);
                } else if (p.length == 3) {
                    id = Integer.parseInt(p[1]);
                    content = unescape(p[2]);
                } else {
                    throw new IllegalArgumentException();
                }
                posts.add(new Post(id, content, when));
                nextPostId = Math.max(nextPostId, id + 1);
                return false;
            }
            case "FOLLOWER": {
                if (p.length < 2) throw new IllegalArgumentException();
                if (followerCount < followers.length) {
                    long since = p.length >= 3 ? Long.parseLong(p[2]) : 0;
                    followers[followerCount++] = new Follower(unescape(p[1]), since);
                }
                return false;
            }
            case "REQUEST": {
                if (p.length < 5) throw new IllegalArgumentException();
                long when = p.length >= 6 ? Long.parseLong(p[5]) : 0;
                int id = Integer.parseInt(p[1]);
                requests.enqueue(new Request(id, unescape(p[2]), RequestType.valueOf(p[3]), unescape(p[4]), when));
                nextRequestId = Math.max(nextRequestId, id + 1);
                return false;
            }
            case "PROCESSED": {
                if (p.length < 7) throw new IllegalArgumentException();
                Request r = new Request(Integer.parseInt(p[1]), unescape(p[2]), RequestType.valueOf(p[3]),
                        unescape(p[4]), Long.parseLong(p[5]));
                r.setProcessedAt(Long.parseLong(p[6]));
                processed.add(r);
                nextRequestId = Math.max(nextRequestId, r.getId() + 1);
                return false;
            }
            case "ACTIVITY": {
                if (p.length < 4) throw new IllegalArgumentException();
                activity.add(new ActivityEntry(Long.parseLong(p[1]), ActivityKind.valueOf(p[2]), unescape(p[3])));
                return false;
            }
            default:
                throw new IllegalArgumentException();
        }
    }

    static String escape(String s) {
        return s.replace("\\", "\\\\").replace("|", "\\p").replace("\r", "").replace("\n", "\\n");
    }

    static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                if (next == 'p') sb.append('|');
                else if (next == 'n') sb.append('\n');
                else sb.append(next);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}

/* ======================================================================================
 *  MYSQL DATABASE (XAMPP / phpMyAdmin)
 * ==================================================================================== */

final class Database {
    private static final String URL = "jdbc:mysql://localhost:3306/social_media_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    private static final String USER = "root";
    private static final String PASSWORD = ""; // Change this if your MySQL root account has a password.

    private Database() { }

    private static Connection connect() throws SQLException {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ex) {
            throw new SQLException("MySQL JDBC Driver not found. Add mysql-connector-j to the NetBeans project Libraries.", ex);
        }
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }

    static String saveProfile(File file, String snapshot) {
        String username = usernameFromFile(file);
        if (username == null) return "Database save failed: could not determine profile username.";
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                String display = "", bio = "";
                long created = System.currentTimeMillis();
                List<String[]> rows = new ArrayList<>();
                for (String line : snapshot.split("\\R")) {
                    String[] a = line.split("\\|", -1);
                    if (a.length == 0) continue;
                    if ("PROFILE".equals(a[0]) && a.length >= 5) {
                        display = SocialMediaManager.unescape(a[1]);
                        username = SocialMediaManager.unescape(a[2]);
                        bio = SocialMediaManager.unescape(a[3]);
                        created = Long.parseLong(a[4]);
                    }
                    rows.add(a);
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO profiles(username,display_name,bio,created_at,updated_at,snapshot) VALUES(?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE display_name=VALUES(display_name),bio=VALUES(bio),created_at=VALUES(created_at),updated_at=VALUES(updated_at),snapshot=VALUES(snapshot)")) {
                    ps.setString(1, username); ps.setString(2, display); ps.setString(3, bio);
                    ps.setLong(4, created); ps.setTimestamp(5, new Timestamp(System.currentTimeMillis())); ps.setString(6, snapshot);
                    ps.executeUpdate();
                }
                String[] tables = {"posts", "followers", "requests", "processed_requests", "activity_history"};
                for (String table : tables) try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + table + " WHERE username=?")) {
                    ps.setString(1, username); ps.executeUpdate();
                }
                for (String[] a : rows) {
                    switch (a[0]) {
                        case "POST": if (a.length >= 4) try (PreparedStatement ps=c.prepareStatement("INSERT INTO posts(username,post_id,created_at,content) VALUES(?,?,?,?)")) {
                            ps.setString(1,username); ps.setInt(2,Integer.parseInt(a[1])); ps.setLong(3,Long.parseLong(a[2])); ps.setString(4,SocialMediaManager.unescape(a[3])); ps.executeUpdate();
                        } break;
                        case "FOLLOWER": if (a.length >= 3) try (PreparedStatement ps=c.prepareStatement("INSERT INTO followers(username,handle,since_at) VALUES(?,?,?)")) {
                            ps.setString(1,username); ps.setString(2,SocialMediaManager.unescape(a[1])); ps.setLong(3,Long.parseLong(a[2])); ps.executeUpdate();
                        } break;
                        case "REQUEST": if (a.length >= 6) try (PreparedStatement ps=c.prepareStatement("INSERT INTO requests(username,request_id,sender,request_type,detail,created_at) VALUES(?,?,?,?,?,?)")) {
                            ps.setString(1,username); ps.setInt(2,Integer.parseInt(a[1])); ps.setString(3,SocialMediaManager.unescape(a[2])); ps.setString(4,a[3]); ps.setString(5,SocialMediaManager.unescape(a[4])); ps.setLong(6,Long.parseLong(a[5])); ps.executeUpdate();
                        } break;
                        case "PROCESSED": if (a.length >= 7) try (PreparedStatement ps=c.prepareStatement("INSERT INTO processed_requests(username,request_id,sender,request_type,detail,created_at,processed_at) VALUES(?,?,?,?,?,?,?)")) {
                            ps.setString(1,username); ps.setInt(2,Integer.parseInt(a[1])); ps.setString(3,SocialMediaManager.unescape(a[2])); ps.setString(4,a[3]); ps.setString(5,SocialMediaManager.unescape(a[4])); ps.setLong(6,Long.parseLong(a[5])); ps.setLong(7,Long.parseLong(a[6])); ps.executeUpdate();
                        } break;
                        case "ACTIVITY": if (a.length >= 4) try (PreparedStatement ps=c.prepareStatement("INSERT INTO activity_history(username,event_time,activity_kind,description) VALUES(?,?,?,?)")) {
                            ps.setString(1,username); ps.setLong(2,Long.parseLong(a[1])); ps.setString(3,a[2]); ps.setString(4,SocialMediaManager.unescape(a[3])); ps.executeUpdate();
                        } break;
                    }
                }
                c.commit();
                return null;
            } catch (Exception ex) {
                c.rollback();
                throw ex;
            } finally { c.setAutoCommit(true); }
        } catch (Exception ex) {
            return "MySQL save failed: " + ex.getMessage();
        }
    }

    static String loadProfile(File file) throws IOException {
        String username = usernameFromFile(file);
        if (username == null) return null;
        try (Connection c=connect(); PreparedStatement ps=c.prepareStatement("SELECT snapshot FROM profiles WHERE username=?")) {
            ps.setString(1,username);
            try (ResultSet rs=ps.executeQuery()) { return rs.next() ? rs.getString(1) : null; }
        } catch (SQLException ex) {
            // If MySQL is not running or the driver is not installed, use the local .smp backup.
            return null;
        }
    }

    static boolean profileExists(String username) {
        try (Connection c=connect(); PreparedStatement ps=c.prepareStatement("SELECT 1 FROM profiles WHERE username=?")) {
            ps.setString(1,username); try (ResultSet rs=ps.executeQuery()) { return rs.next(); }
        } catch (SQLException ex) { return false; }
    }

    static boolean deleteProfile(String username) {
        try (Connection c=connect(); PreparedStatement ps=c.prepareStatement("DELETE FROM profiles WHERE username=?")) {
            ps.setString(1,username); return ps.executeUpdate() > 0;
        } catch (SQLException ex) { return false; }
    }

    static List<ProfileSummary> listProfiles() {
        List<ProfileSummary> out = new ArrayList<>();
        try (Connection c=connect(); PreparedStatement ps=c.prepareStatement(
                "SELECT p.username,p.display_name,p.bio,p.updated_at,(SELECT COUNT(*) FROM posts x WHERE x.username=p.username),(SELECT COUNT(*) FROM followers f WHERE f.username=p.username) FROM profiles p ORDER BY p.updated_at DESC");
             ResultSet rs=ps.executeQuery()) {
            while (rs.next()) {
                Timestamp t=rs.getTimestamp(4);
                out.add(new ProfileSummary(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(5),rs.getInt(6),t==null?System.currentTimeMillis():t.getTime()));
            }
            return out;
        } catch (SQLException ex) { return null; }
    }

    private static String usernameFromFile(File file) {
        String name=file.getName();
        if (!name.startsWith("profile_") || !name.endsWith(".smp")) return null;
        return name.substring(8,name.length()-4);
    }
}

/* ======================================================================================
 *  PROFILE STORAGE (one file per profile inside the data folder)
 * ==================================================================================== */

class ProfileSummary {
    final String username;
    final String displayName;
    final String bio;
    final int posts;
    final int followers;
    final long lastModified;

    ProfileSummary(String username, String displayName, String bio, int posts, int followers, long lastModified) {
        this.username = username;
        this.displayName = displayName;
        this.bio = bio;
        this.posts = posts;
        this.followers = followers;
        this.lastModified = lastModified;
    }
}

class ProfileStore {
    private final File dir;

    ProfileStore(File dir) {
        this.dir = dir;
        dir.mkdirs();
    }

    static String fileName(String username) {
        return "profile_" + username + ".smp";
    }

    File fileFor(String username) {
        return new File(dir, fileName(username));
    }

    boolean exists(String username) {
        return Database.profileExists(username) || fileFor(username).exists();
    }

    boolean delete(String username) {
        boolean dbDeleted = Database.deleteProfile(username);
        boolean fileDeleted = !fileFor(username).exists() || fileFor(username).delete();
        return dbDeleted || fileDeleted;
    }

    List<ProfileSummary> list() {
        List<ProfileSummary> databaseProfiles = Database.listProfiles();
        List<ProfileSummary> out = databaseProfiles == null ? new ArrayList<>() : new ArrayList<>(databaseProfiles);
        Set<String> alreadyListed = new HashSet<>();
        for (ProfileSummary summary : out) alreadyListed.add(summary.username);
        File[] files = dir.listFiles((d, name) -> name.startsWith("profile_") && name.endsWith(".smp"));
        if (files == null) {
            return out;
        }
        for (File f : files) {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String display = null;
                String user = null;
                String bio = "";
                int posts = 0;
                int fol = 0;
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith("PROFILE|")) {
                        String[] p = line.split("\\|", -1);
                        if (p.length >= 4) {
                            display = SocialMediaManager.unescape(p[1]);
                            user = SocialMediaManager.unescape(p[2]);
                            bio = SocialMediaManager.unescape(p[3]);
                        }
                    } else if (line.startsWith("POST|")) {
                        posts++;
                    } else if (line.startsWith("FOLLOWER|")) {
                        fol++;
                    }
                }
                if (user != null && !alreadyListed.contains(user)) {
                    out.add(new ProfileSummary(user, display, bio, posts, fol, f.lastModified()));
                    alreadyListed.add(user);
                }
            } catch (IOException ignored) {
                // unreadable files are simply not listed
            }
        }
        out.sort((a, b) -> Long.compare(b.lastModified, a.lastModified));
        return out;
    }

    /** Imports the old single-file save (social_media_state.txt) the first time the new version runs. */
    void migrateLegacy(File legacy) {
        if (!legacy.isFile() || !list().isEmpty()) {
            return;
        }
        try {
            SocialMediaManager m = SocialMediaManager.load(legacy);
            if (SocialMediaManager.validateHandle(m.getProfileUsername()) != null) {
                return;
            }
            File target = fileFor(m.getProfileUsername());
            if (target.exists()) {
                return;
            }
            m.relocate(target);
            m.addSystemNote("Imported from " + legacy.getName());
            if (m.save() == null) {
                legacy.renameTo(new File(legacy.getPath() + ".migrated"));
            }
        } catch (IOException ignored) {
            // leave the old file alone
        }
    }
}

/* ======================================================================================
 *  UI TOOLKIT: theme, painting helpers and small custom components
 * ==================================================================================== */

final class Theme {
    static final Color SIDEBAR = new Color(0x0F172A);
    static final Color SIDEBAR_HOVER = new Color(0x1E293B);
    static final Color SIDEBAR_TEXT = new Color(0xCBD5E1);
    static final Color SIDEBAR_MUTED = new Color(0x64748B);
    static final Color BG = new Color(0xF1F5F9);
    static final Color CARD = Color.WHITE;
    static final Color BORDER = new Color(0xE2E8F0);
    static final Color BORDER_STRONG = new Color(0xCBD5E1);
    static final Color FIELD_BG = new Color(0xF8FAFC);
    static final Color TEXT = new Color(0x0F172A);
    static final Color MUTED = new Color(0x64748B);
    static final Color ACCENT = new Color(0x6366F1);
    static final Color ACCENT_DARK = new Color(0x4F46E5);
    static final Color ACCENT_SOFT = new Color(0xE0E7FF);
    static final Color DANGER = new Color(0xEF4444);
    static final Color DANGER_DARK = new Color(0xDC2626);
    static final Color DANGER_SOFT = new Color(0xFEE2E2);
    static final Color SUCCESS = new Color(0x10B981);
    static final Color SUCCESS_DARK = new Color(0x059669);
    static final Color WARN = new Color(0xF59E0B);
    static final Color SKY = new Color(0x0EA5E9);
    static final Color PINK = new Color(0xEC4899);

    private static final String FAMILY = pickFamily();

    private Theme() {
    }

    private static String pickFamily() {
        Set<String> have = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        String[] wanted = {"Segoe UI", "Inter", "SF Pro Text", "Helvetica Neue", "Roboto", "Ubuntu", "Noto Sans", "Arial"};
        for (String f : wanted) {
            if (have.contains(f)) {
                return f;
            }
        }
        return Font.SANS_SERIF;
    }

    static Font font(int style, float size) {
        return new Font(FAMILY, style, 12).deriveFont(style, size);
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    static void aa(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    static Color kindColor(ActivityKind k) {
        switch (k) {
            case PROFILE:
                return ACCENT;
            case POST:
                return SKY;
            case FOLLOWER:
                return SUCCESS;
            case REQUEST:
                return WARN;
            case UNDO:
                return PINK;
            default:
                return MUTED;
        }
    }
}

final class Fmt {
    private static final SimpleDateFormat FULL = new SimpleDateFormat("dd MMM yyyy, HH:mm");
    private static final SimpleDateFormat DAY = new SimpleDateFormat("dd MMM yyyy");

    private Fmt() {
    }

    static synchronized String full(long t) {
        return t <= 0 ? "earlier" : FULL.format(new Date(t));
    }

    static synchronized String day(long t) {
        return t <= 0 ? "earlier" : DAY.format(new Date(t));
    }

    static String ago(long t) {
        if (t <= 0) {
            return "earlier";
        }
        long s = Math.max(0, (System.currentTimeMillis() - t) / 1000);
        if (s < 45) return "just now";
        if (s < 3600) return Math.max(1, s / 60) + " min ago";
        if (s < 86400) return (s / 3600) + " h ago";
        if (s < 7 * 86400) return (s / 86400) + " d ago";
        return day(t);
    }
}

final class Ui {
    private Ui() {
    }

    static JLabel label(String text, int style, float size, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(style, size));
        l.setForeground(color);
        return l;
    }

    static JPanel vbox() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        return p;
    }

    static void onChange(JTextComponent c, Runnable r) {
        c.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                r.run();
            }
        });
    }

    /** Centered "nothing here" message used by empty lists. */
    static JComponent emptyState(String title, String subtitle) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        JPanel box = vbox();
        JLabel t = label(title, Font.BOLD, 16f, Theme.TEXT);
        JLabel s = label(subtitle, Font.PLAIN, 13.5f, Theme.MUTED);
        t.setAlignmentX(Component.CENTER_ALIGNMENT);
        s.setAlignmentX(Component.CENTER_ALIGNMENT);
        box.add(t);
        box.add(Box.createVerticalStrut(4));
        box.add(s);
        p.add(box);
        p.setPreferredSize(new Dimension(200, 150));
        return p;
    }

    /** A label + input stacked vertically. */
    static JPanel labeled(String text, JComponent input) {
        JPanel p = vbox();
        JLabel l = label(text, Font.BOLD, 12.5f, Theme.MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        input.setAlignmentX(Component.LEFT_ALIGNMENT);
        input.setMaximumSize(new Dimension(Integer.MAX_VALUE, input.getPreferredSize().height));
        p.add(l);
        p.add(Box.createVerticalStrut(5));
        p.add(input);
        return p;
    }
}

/** Panel that always matches the width of its scroll pane. */
class ScrollablePanel extends JPanel implements Scrollable {
    ScrollablePanel(LayoutManager lm) {
        super(lm);
        setOpaque(false);
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 24;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return Math.max(60, visibleRect.height - 40);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }
}

/** A scroll pane that rebuilds its rows whenever its width changes (so text re-wraps). */
class ListView extends JScrollPane {
    private final ScrollablePanel box = new ScrollablePanel(null);
    private final Function<Integer, List<JComponent>> builder;
    private final Timer resizeTimer;
    private int lastWidth = -1;

    ListView(Function<Integer, List<JComponent>> builder) {
        super();
        this.builder = builder;
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        setViewportView(box);
        setBorder(null);
        setViewportBorder(null);
        setOpaque(false);
        getViewport().setOpaque(false);
        setHorizontalScrollBarPolicy(HORIZONTAL_SCROLLBAR_NEVER);
        getVerticalScrollBar().setUnitIncrement(20);
        resizeTimer = new Timer(100, e -> refresh());
        resizeTimer.setRepeats(false);
        getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (getViewport().getWidth() != lastWidth) {
                    resizeTimer.restart();
                }
            }
        });
    }

    void refresh() {
        lastWidth = getViewport().getWidth();
        int width = lastWidth > 50 ? lastWidth : 640;
        box.removeAll();
        for (JComponent row : builder.apply(width)) {
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            Dimension pref = row.getPreferredSize();
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, pref.height));
            box.add(row);
            box.add(Box.createVerticalStrut(10));
        }
        box.revalidate();
        box.repaint();
    }
}

/** White rounded surface with a soft shadow. */
class Card extends JPanel {
    Card(LayoutManager lm) {
        super(lm);
        setOpaque(false);
        setBorder(new EmptyBorder(18, 20, 20, 20));
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(new Color(15, 23, 42, 14));
        g2.fill(new RoundRectangle2D.Float(0, 2, w, h - 2, 18, 18));
        g2.setColor(Theme.CARD);
        g2.fill(new RoundRectangle2D.Float(0, 0, w, h - 2, 18, 18));
        g2.setColor(Theme.BORDER);
        g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 3, 18, 18));
        g2.dispose();
        super.paintComponent(g);
    }
}

/** Flat tinted row used inside cards and lists. */
class SoftRow extends JPanel {
    private final Color bg;
    private final Color border;

    SoftRow(LayoutManager lm, Color bg, Color border) {
        super(lm);
        this.bg = bg;
        this.border = border;
        setOpaque(false);
        setBorder(new EmptyBorder(12, 14, 12, 14));
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setColor(bg);
        g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));
        if (border != null) {
            g2.setColor(border);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 14, 14));
        }
        g2.dispose();
        super.paintComponent(g);
    }
}

class StatCard extends Card {
    private final JLabel value;

    StatCard(String caption, Color accent) {
        super(new BorderLayout(0, 6));
        setBorder(new EmptyBorder(16, 20, 18, 20));
        value = Ui.label("0", Font.BOLD, 30f, accent);
        add(Ui.label(caption, Font.PLAIN, 13f, Theme.MUTED), BorderLayout.NORTH);
        add(value, BorderLayout.CENTER);
    }

    void setValue(String v) {
        value.setText(v);
    }
}

class RoundButton extends JButton {
    enum Kind { PRIMARY, SECONDARY, DANGER, SOFT_DANGER, SOFT }

    private final Kind kind;
    private boolean hover;
    private boolean pressed;

    RoundButton(String text, Kind kind) {
        this(text, kind, false);
    }

    RoundButton(String text, Kind kind, boolean small) {
        super(text);
        this.kind = kind;
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Theme.font(Font.BOLD, small ? 12.5f : 13.5f));
        setBorder(small ? new EmptyBorder(7, 14, 7, 14) : new EmptyBorder(10, 20, 10, 20));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                pressed = false;
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                pressed = true;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                pressed = false;
                repaint();
            }
        });
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        Insets in = getInsets();
        return new Dimension(fm.stringWidth(getText()) + in.left + in.right, fm.getHeight() + in.top + in.bottom);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        Color bg;
        Color fg;
        switch (kind) {
            case SECONDARY:
                bg = pressed ? new Color(0xE2E8F0) : hover ? new Color(0xF1F5F9) : Color.WHITE;
                fg = Theme.TEXT;
                break;
            case DANGER:
                bg = pressed ? new Color(0xB91C1C) : hover ? Theme.DANGER_DARK : Theme.DANGER;
                fg = Color.WHITE;
                break;
            case SOFT_DANGER:
                bg = pressed ? new Color(0xFCA5A5) : hover ? new Color(0xFECACA) : Theme.DANGER_SOFT;
                fg = Theme.DANGER_DARK;
                break;
            case SOFT:
                bg = pressed ? new Color(0xC7D2FE) : hover ? new Color(0xD5DCFE) : Theme.ACCENT_SOFT;
                fg = Theme.ACCENT_DARK;
                break;
            default:
                bg = pressed ? new Color(0x4338CA) : hover ? Theme.ACCENT_DARK : Theme.ACCENT;
                fg = Color.WHITE;
        }
        if (!isEnabled()) {
            bg = new Color(0xE2E8F0);
            fg = new Color(0x94A3B8);
        }
        int w = getWidth();
        int h = getHeight();
        g2.setColor(bg);
        g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 12, 12));
        if (kind == Kind.SECONDARY) {
            g2.setColor(Theme.BORDER_STRONG);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 12, 12));
        }
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(fg);
        g2.drawString(getText(), (w - fm.stringWidth(getText())) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
        g2.dispose();
    }
}

class RoundField extends JTextField {
    private final String hint;

    RoundField(String hint) {
        this.hint = hint;
        setOpaque(false);
        setBorder(new EmptyBorder(10, 13, 10, 13));
        setFont(Theme.font(Font.PLAIN, 14f));
        setForeground(Theme.TEXT);
        setCaretColor(Theme.ACCENT);
        setSelectionColor(Theme.ACCENT_SOFT);
        setSelectedTextColor(Theme.TEXT);
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }
        });
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setColor(Theme.FIELD_BG);
        g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
        g2.dispose();
        super.paintComponent(g);
        Graphics2D g3 = (Graphics2D) g.create();
        Theme.aa(g3);
        if (getText().isEmpty()) {
            g3.setFont(getFont());
            g3.setColor(new Color(0x94A3B8));
            FontMetrics fm = g3.getFontMetrics();
            g3.drawString(hint, getInsets().left, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        }
        boolean focus = isFocusOwner();
        g3.setStroke(new BasicStroke(focus ? 1.6f : 1f));
        g3.setColor(focus ? Theme.ACCENT : Theme.BORDER_STRONG);
        g3.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 12, 12));
        g3.dispose();
    }
}

class RoundArea extends JTextArea {
    private final String hint;

    RoundArea(String hint, int rows) {
        super(rows, 20);
        this.hint = hint;
        setLineWrap(true);
        setWrapStyleWord(true);
        setOpaque(false);
        setBorder(new EmptyBorder(11, 13, 11, 13));
        setFont(Theme.font(Font.PLAIN, 14f));
        setForeground(Theme.TEXT);
        setCaretColor(Theme.ACCENT);
        setSelectionColor(Theme.ACCENT_SOFT);
        setSelectedTextColor(Theme.TEXT);
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }
        });
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setColor(Theme.FIELD_BG);
        g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
        g2.dispose();
        super.paintComponent(g);
        Graphics2D g3 = (Graphics2D) g.create();
        Theme.aa(g3);
        if (getText().isEmpty()) {
            g3.setFont(getFont());
            g3.setColor(new Color(0x94A3B8));
            FontMetrics fm = g3.getFontMetrics();
            g3.drawString(hint, getInsets().left, getInsets().top + fm.getAscent());
        }
        boolean focus = isFocusOwner();
        g3.setStroke(new BasicStroke(focus ? 1.6f : 1f));
        g3.setColor(focus ? Theme.ACCENT : Theme.BORDER_STRONG);
        g3.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 12, 12));
        g3.dispose();
    }
}

/** Two or more mutually exclusive choices drawn as one pill. */
class SegmentedControl extends JComponent {
    private final String[] labels;
    private int selected = 0;

    SegmentedControl(String... labels) {
        this.labels = labels;
        setFont(Theme.font(Font.BOLD, 13f));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int segment = Math.max(1, getWidth() / SegmentedControl.this.labels.length);
                selected = Math.min(SegmentedControl.this.labels.length - 1, e.getX() / segment);
                repaint();
            }
        });
    }

    int getSelectedIndex() {
        return selected;
    }

    private int segmentWidth() {
        FontMetrics fm = getFontMetrics(getFont());
        int max = 0;
        for (String l : labels) {
            max = Math.max(max, fm.stringWidth(l));
        }
        return max + 36;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(segmentWidth() * labels.length + 8, 42);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.FIELD_BG);
        g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 12, 12));
        g2.setColor(Theme.BORDER_STRONG);
        g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 12, 12));
        int seg = (w - 8) / labels.length;
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        for (int i = 0; i < labels.length; i++) {
            int x = 4 + i * seg;
            if (i == selected) {
                g2.setColor(Theme.ACCENT);
                g2.fill(new RoundRectangle2D.Float(x, 4, seg, h - 8, 9, 9));
            }
            g2.setColor(i == selected ? Color.WHITE : Theme.MUTED);
            g2.drawString(labels[i], x + (seg - fm.stringWidth(labels[i])) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
        }
        g2.dispose();
    }
}

class Pill extends JComponent {
    private String text;
    private final Color bg;
    private final Color fg;

    Pill(String text, Color bg, Color fg) {
        this.text = text;
        this.bg = bg;
        this.fg = fg;
        setFont(Theme.font(Font.BOLD, 11.5f));
    }

    void setText(String t) {
        this.text = t;
        revalidate();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        return new Dimension(fm.stringWidth(text) + 18, fm.getHeight() + 6);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setColor(bg);
        g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), getHeight(), getHeight()));
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(fg);
        g2.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        g2.dispose();
    }
}

class Dot extends JComponent {
    private final Color color;
    private final int d;

    Dot(Color color, int d) {
        this.color = color;
        this.d = d;
        setPreferredSize(new Dimension(d, d));
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setColor(color);
        g2.fill(new Ellipse2D.Float(0, 0, d, d));
        g2.dispose();
    }
}

class Avatar extends JComponent {
    private static final Color[] PALETTE = {
            new Color(0x6366F1), new Color(0x0EA5E9), new Color(0x10B981), new Color(0xF59E0B),
            new Color(0xEC4899), new Color(0x8B5CF6), new Color(0xEF4444), new Color(0x14B8A6)
    };
    private final int size;
    private String initials = "?";
    private Color color = Theme.ACCENT;

    Avatar(int size) {
        this.size = size;
        setPreferredSize(new Dimension(size, size));
    }

    void set(String displayName, String seed) {
        initials = initialsOf(displayName, seed);
        color = PALETTE[Math.floorMod(seed.hashCode(), PALETTE.length)];
        repaint();
    }

    private static String initialsOf(String name, String seed) {
        StringBuilder sb = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (Character.isLetterOrDigit(c)) {
                    sb.append(Character.toUpperCase(c));
                    break;
                }
            }
            if (sb.length() == 2) {
                break;
            }
        }
        if (sb.length() == 0) {
            sb.append(seed.isEmpty() ? '?' : Character.toUpperCase(seed.charAt(0)));
        }
        return sb.toString();
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setPaint(new GradientPaint(0, 0, color.brighter(), size, size, color.darker()));
        g2.fill(new Ellipse2D.Float(0, 0, size, size));
        g2.setFont(Theme.font(Font.BOLD, size * 0.38f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(Color.WHITE);
        g2.drawString(initials, (size - fm.stringWidth(initials)) / 2f, (size - fm.getHeight()) / 2f + fm.getAscent());
        g2.dispose();
    }
}

/** Text that wraps to a fixed width (breaks very long words too), so rows get the right height. */
class WrapText extends JComponent {
    private final String text;
    private final int width;
    private final Color color;

    WrapText(String text, int width, Font font, Color color) {
        this.text = text;
        this.width = width;
        this.color = color;
        setFont(font);
    }

    static List<String> wrap(String text, FontMetrics fm, int maxW) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                if (word.isEmpty()) {
                    continue;
                }
                if (fm.stringWidth(word) > maxW) {
                    if (line.length() > 0) {
                        out.add(line.toString());
                        line.setLength(0);
                    }
                    StringBuilder chunk = new StringBuilder();
                    for (int i = 0; i < word.length(); i++) {
                        if (fm.stringWidth(chunk.toString() + word.charAt(i)) > maxW && chunk.length() > 0) {
                            out.add(chunk.toString());
                            chunk.setLength(0);
                        }
                        chunk.append(word.charAt(i));
                    }
                    line.append(chunk);
                } else if (line.length() == 0) {
                    line.append(word);
                } else if (fm.stringWidth(line + " " + word) <= maxW) {
                    line.append(' ').append(word);
                } else {
                    out.add(line.toString());
                    line.setLength(0);
                    line.append(word);
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    private List<String> lines() {
        return wrap(text, getFontMetrics(getFont()), Math.max(40, width - 4));
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        int lineH = fm.getHeight() + 3;
        return new Dimension(width, lines().size() * lineH);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setFont(getFont());
        g2.setColor(color);
        FontMetrics fm = g2.getFontMetrics();
        int lineH = fm.getHeight() + 3;
        int y = fm.getAscent();
        for (String l : lines()) {
            g2.drawString(l, 0, y);
            y += lineH;
        }
        g2.dispose();
    }
}

/** Bottom notification bar ("toast"). */
class Toast extends JComponent {
    private String text;
    private boolean ok;
    private final Timer timer;

    Toast() {
        setPreferredSize(new Dimension(10, 62));
        timer = new Timer(4000, e -> {
            text = null;
            repaint();
        });
        timer.setRepeats(false);
    }

    void show(String message, boolean ok) {
        this.text = message;
        this.ok = ok;
        repaint();
        timer.restart();
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (text == null) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        g2.setFont(Theme.font(Font.BOLD, 13.5f));
        FontMetrics fm = g2.getFontMetrics();
        String t = text;
        int maxW = getWidth() - 100;
        while (fm.stringWidth(t) > maxW && t.length() > 4) {
            t = t.substring(0, t.length() - 4) + "...";
        }
        int w = fm.stringWidth(t) + 58;
        int h = 40;
        int x = Math.max(16, (getWidth() - w) / 2);
        int y = (getHeight() - h) / 2 - 2;
        g2.setColor(new Color(15, 23, 42, 30));
        g2.fill(new RoundRectangle2D.Float(x, y + 3, w, h, h, h));
        g2.setColor(ok ? Theme.SUCCESS_DARK : Theme.DANGER_DARK);
        g2.fill(new RoundRectangle2D.Float(x, y, w, h, h, h));
        g2.setColor(Color.WHITE);
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int cx = x + 24;
        int cy = y + h / 2;
        if (ok) {
            Path2D check = new Path2D.Float();
            check.moveTo(cx - 5, cy);
            check.lineTo(cx - 1.5, cy + 4);
            check.lineTo(cx + 5, cy - 4);
            g2.draw(check);
        } else {
            g2.draw(new Line2D.Float(cx, cy - 5, cx, cy + 1));
            g2.fill(new Ellipse2D.Float(cx - 1.2f, cy + 3.6f, 2.6f, 2.6f));
        }
        g2.drawString(t, x + 40, y + (h - fm.getHeight()) / 2 + fm.getAscent());
        g2.dispose();
    }
}

final class Icons {
    static final int GRID = 0;
    static final int DOC = 1;
    static final int PEOPLE = 2;
    static final int MAIL = 3;
    static final int CLOCK = 4;
    static final int UNDO = 5;
    static final int SWITCH = 6;

    private Icons() {
    }

    /** Draws a simple line icon designed on a 20x20 grid. */
    static void paint(Graphics2D g0, int kind, int x, int y, int size, Color color) {
        Graphics2D g = (Graphics2D) g0.create();
        Theme.aa(g);
        g.translate(x, y);
        float u = size / 20f;
        g.scale(u, u);
        g.setColor(color);
        g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (kind) {
            case GRID:
                g.draw(new RoundRectangle2D.Float(2.5f, 2.5f, 5.5f, 5.5f, 2, 2));
                g.draw(new RoundRectangle2D.Float(12, 2.5f, 5.5f, 5.5f, 2, 2));
                g.draw(new RoundRectangle2D.Float(2.5f, 12, 5.5f, 5.5f, 2, 2));
                g.draw(new RoundRectangle2D.Float(12, 12, 5.5f, 5.5f, 2, 2));
                break;
            case DOC:
                g.draw(new RoundRectangle2D.Float(3.5f, 2.5f, 13, 15, 3, 3));
                g.draw(new Line2D.Float(7, 7.5f, 13, 7.5f));
                g.draw(new Line2D.Float(7, 10.5f, 13, 10.5f));
                g.draw(new Line2D.Float(7, 13.5f, 10.5f, 13.5f));
                break;
            case PEOPLE:
                g.draw(new Ellipse2D.Float(6.8f, 3, 6.4f, 6.4f));
                g.draw(new Arc2D.Float(3.5f, 11.5f, 13, 12, 0, 180, Arc2D.OPEN));
                break;
            case MAIL: {
                g.draw(new RoundRectangle2D.Float(2.5f, 4.5f, 15, 11, 3, 3));
                Path2D p = new Path2D.Float();
                p.moveTo(3.5, 6);
                p.lineTo(10, 11);
                p.lineTo(16.5, 6);
                g.draw(p);
                break;
            }
            case CLOCK:
                g.draw(new Ellipse2D.Float(2.5f, 2.5f, 15, 15));
                g.draw(new Line2D.Float(10, 5.8f, 10, 10));
                g.draw(new Line2D.Float(10, 10, 13.2f, 12));
                break;
            case UNDO: {
                Path2D arrow = new Path2D.Float();
                arrow.moveTo(7.5, 4);
                arrow.lineTo(3.5, 8);
                arrow.lineTo(7.5, 12);
                g.draw(arrow);
                Path2D curve = new Path2D.Float();
                curve.moveTo(4, 8);
                curve.lineTo(11, 8);
                curve.curveTo(15, 8, 17, 10, 17, 12.5);
                curve.curveTo(17, 15.5, 15, 17, 12, 17);
                curve.lineTo(8.5, 17);
                g.draw(curve);
                break;
            }
            case SWITCH: {
                g.draw(new Line2D.Float(3, 7, 16.5f, 7));
                Path2D h1 = new Path2D.Float();
                h1.moveTo(12.8, 3.6);
                h1.lineTo(16.5, 7);
                h1.lineTo(12.8, 10.4);
                g.draw(h1);
                g.draw(new Line2D.Float(17, 14, 3.5f, 14));
                Path2D h2 = new Path2D.Float();
                h2.moveTo(7.2, 10.6);
                h2.lineTo(3.5, 14);
                h2.lineTo(7.2, 17.4);
                g.draw(h2);
                break;
            }
            default:
                break;
        }
        g.dispose();
    }
}

class NavButton extends JButton {
    private final int icon;
    private boolean active;
    private boolean hover;
    private int badge;

    NavButton(String text, int icon) {
        super(text);
        this.icon = icon;
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Theme.font(Font.BOLD, 13.5f));
        setPreferredSize(new Dimension(210, 42));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        setAlignmentX(Component.LEFT_ALIGNMENT);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }
        });
    }

    void setActive(boolean a) {
        active = a;
        repaint();
    }

    void setBadge(int b) {
        badge = b;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.aa(g2);
        int w = getWidth();
        int h = getHeight();
        if (active) {
            g2.setColor(Theme.ACCENT);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 12, 12));
        } else if (hover && isEnabled()) {
            g2.setColor(Theme.SIDEBAR_HOVER);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 12, 12));
        }
        Color fg = !isEnabled() ? new Color(0x475569) : (active || hover) ? Color.WHITE : Theme.SIDEBAR_TEXT;
        Icons.paint(g2, icon, 14, (h - 18) / 2, 18, fg);
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(fg);
        g2.drawString(getText(), 44, (h - fm.getHeight()) / 2 + fm.getAscent());
        if (badge > 0) {
            String t = String.valueOf(badge);
            g2.setFont(Theme.font(Font.BOLD, 11.5f));
            FontMetrics bf = g2.getFontMetrics();
            int bw = Math.max(22, bf.stringWidth(t) + 14);
            int bh = 20;
            int bx = w - bw - 12;
            int by = (h - bh) / 2;
            g2.setColor(active ? new Color(255, 255, 255, 60) : Theme.ACCENT);
            g2.fill(new RoundRectangle2D.Float(bx, by, bw, bh, bh, bh));
            g2.setColor(Color.WHITE);
            g2.drawString(t, bx + (bw - bf.stringWidth(t)) / 2, by + (bh - bf.getHeight()) / 2 + bf.getAscent());
        }
        g2.dispose();
    }
}

/* ======================================================================================
 *  MAIN APPLICATION PANEL
 * ==================================================================================== */

class AppPanel extends JPanel {
    private static final int MAX_ACTIVITY_ROWS = 200;

    private final ProfileStore store;
    private SocialMediaManager manager;
    private final CardLayout cardLayout = new CardLayout();
    private final JPanel contentPanel = new JPanel(cardLayout);
    private final Toast toast = new Toast();
    private final Map<String, NavButton> navButtons = new LinkedHashMap<>();
    private final Map<String, Runnable> pageRefresh = new LinkedHashMap<>();
    private NavButton undoNav;
    private Avatar sideAvatar;
    private JLabel sideName;
    private JLabel sideHandle;

    AppPanel(ProfileStore store, SocialMediaManager manager) {
        super(new BorderLayout());
        this.store = store;
        this.manager = manager;
        setBackground(Theme.BG);

        add(buildSidebar(), BorderLayout.WEST);

        JPanel right = new JPanel(new BorderLayout());
        right.setOpaque(false);
        contentPanel.setOpaque(false);
        contentPanel.add(buildOverviewPage(), "OVERVIEW");
        contentPanel.add(buildPostsPage(), "POSTS");
        contentPanel.add(buildFollowersPage(), "FOLLOWERS");
        contentPanel.add(buildRequestsPage(), "REQUESTS");
        contentPanel.add(buildActivityPage(), "ACTIVITY");
        right.add(contentPanel, BorderLayout.CENTER);
        right.add(toast, BorderLayout.SOUTH);
        add(right, BorderLayout.CENTER);

        int mask;
        try {
            mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (HeadlessException ex) {
            mask = InputEvent.CTRL_DOWN_MASK;
        }
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, mask), "undo");
        getActionMap().put("undo", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                doUndo();
            }
        });

        adoptManager(manager);
    }

    void saveNow() {
        manager.save();
    }

    void showPage(String page) {
        for (Map.Entry<String, NavButton> e : navButtons.entrySet()) {
            e.getValue().setActive(e.getKey().equals(page));
        }
        pageRefresh.get(page).run();
        cardLayout.show(contentPanel, page);
    }

    private void adoptManager(SocialMediaManager m) {
        this.manager = m;
        m.logSessionStart();
        showPage("OVERVIEW");
        updateSidebar();
        if (m.getLoadWarnings() > 0) {
            toast.show(m.getLoadWarnings() + " unreadable line(s) in the profile file were skipped.", false);
        }
    }

    private void refreshAll() {
        for (Runnable r : pageRefresh.values()) {
            r.run();
        }
        updateSidebar();
        String saveError = manager.getLastSaveError();
        if (saveError != null) {
            toast.show(saveError, false);
        }
    }

    private void say(String message, boolean ok) {
        toast.show(message, ok);
    }

    /* ---------------------------------- sidebar ---------------------------------- */

    private JComponent buildSidebar() {
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBackground(Theme.SIDEBAR);
        side.setBorder(new EmptyBorder(24, 18, 18, 18));
        side.setPreferredSize(new Dimension(254, 0));

        // brand
        JPanel brand = new JPanel(new BorderLayout(12, 0));
        brand.setOpaque(false);
        JComponent logo = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.aa(g2);
                g2.setPaint(new GradientPaint(0, 0, new Color(0x818CF8), 38, 38, Theme.ACCENT_DARK));
                g2.fill(new RoundRectangle2D.Float(0, 0, 38, 38, 12, 12));
                g2.setColor(Color.WHITE);
                g2.setFont(Theme.font(Font.BOLD, 20f));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString("A", (38 - fm.stringWidth("A")) / 2, (38 - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        };
        logo.setPreferredSize(new Dimension(38, 38));
        JPanel names = Ui.vbox();
        names.add(Ui.label("Account Manager", Font.BOLD, 15.5f, Color.WHITE));
        names.add(Ui.label("Social media suite", Font.PLAIN, 12f, Theme.SIDEBAR_MUTED));
        brand.add(logo, BorderLayout.WEST);
        brand.add(names, BorderLayout.CENTER);
        brand.setAlignmentX(Component.LEFT_ALIGNMENT);
        brand.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        side.add(brand);
        side.add(Box.createVerticalStrut(22));

        // profile chip
        JPanel chip = new JPanel(new BorderLayout(12, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.aa(g2);
                g2.setColor(Theme.SIDEBAR_HOVER);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));
                g2.dispose();
            }
        };
        chip.setOpaque(false);
        chip.setBorder(new EmptyBorder(11, 12, 11, 12));
        sideAvatar = new Avatar(40);
        sideName = Ui.label("", Font.BOLD, 13.5f, Color.WHITE);
        sideHandle = Ui.label("", Font.PLAIN, 12f, Theme.SIDEBAR_MUTED);
        JPanel who = Ui.vbox();
        who.add(sideName);
        who.add(Box.createVerticalStrut(2));
        who.add(sideHandle);
        JPanel avWrap = new JPanel(new GridBagLayout());
        avWrap.setOpaque(false);
        avWrap.add(sideAvatar);
        chip.add(avWrap, BorderLayout.WEST);
        chip.add(who, BorderLayout.CENTER);
        chip.setAlignmentX(Component.LEFT_ALIGNMENT);
        chip.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
        side.add(chip);
        side.add(Box.createVerticalStrut(26));

        JLabel menu = Ui.label("MENU", Font.BOLD, 11f, Theme.SIDEBAR_MUTED);
        menu.setBorder(new EmptyBorder(0, 6, 0, 0));
        menu.setAlignmentX(Component.LEFT_ALIGNMENT);
        side.add(menu);
        side.add(Box.createVerticalStrut(8));

        addNav(side, "OVERVIEW", "Overview", Icons.GRID);
        addNav(side, "POSTS", "Posts", Icons.DOC);
        addNav(side, "FOLLOWERS", "Followers", Icons.PEOPLE);
        addNav(side, "REQUESTS", "Requests", Icons.MAIL);
        addNav(side, "ACTIVITY", "Activity", Icons.CLOCK);

        side.add(Box.createVerticalGlue());

        undoNav = new NavButton("Undo last action", Icons.UNDO);
        undoNav.addActionListener(e -> doUndo());
        side.add(undoNav);
        side.add(Box.createVerticalStrut(4));
        NavButton switchNav = new NavButton("Switch profile", Icons.SWITCH);
        switchNav.addActionListener(e -> switchProfile());
        side.add(switchNav);
        side.add(Box.createVerticalStrut(16));

        JLabel credit1 = Ui.label("Huzaifa Shakir & Bilal Amin", Font.PLAIN, 11.5f, Theme.SIDEBAR_MUTED);
        JLabel credit2 = Ui.label("BSSE 3rd Sem \u00B7 Data Structures", Font.PLAIN, 11.5f, Theme.SIDEBAR_MUTED);
        credit1.setBorder(new EmptyBorder(0, 6, 0, 0));
        credit2.setBorder(new EmptyBorder(0, 6, 0, 0));
        credit1.setAlignmentX(Component.LEFT_ALIGNMENT);
        credit2.setAlignmentX(Component.LEFT_ALIGNMENT);
        side.add(credit1);
        side.add(Box.createVerticalStrut(2));
        side.add(credit2);
        return side;
    }

    private void addNav(JPanel side, String page, String text, int icon) {
        NavButton b = new NavButton(text, icon);
        b.addActionListener(e -> showPage(page));
        navButtons.put(page, b);
        side.add(b);
        side.add(Box.createVerticalStrut(4));
    }

    private void updateSidebar() {
        sideAvatar.set(manager.getProfileDisplayName(), manager.getProfileUsername());
        sideName.setText(manager.getProfileDisplayName());
        sideHandle.setText("@" + manager.getProfileUsername());
        navButtons.get("REQUESTS").setBadge(manager.getPendingCount());
        undoNav.setEnabled(manager.canUndo());
        undoNav.setToolTipText(manager.canUndo() ? "Undo " + manager.peekUndoLabel() + " (Ctrl+Z)" : "Nothing to undo");
    }

    private void doUndo() {
        Result r = manager.undo();
        refreshAll();
        say(r.message, r.ok);
    }

    private void switchProfile() {
        manager.save();
        Window w = SwingUtilities.getWindowAncestor(this);
        Frame owner = w instanceof Frame ? (Frame) w : null;
        SocialMediaManager picked = ProfileChooser.choose(owner, store, manager.getProfileUsername());
        if (picked != null) {
            adoptManager(picked);
        }
    }

    /* ---------------------------------- shared page helpers ---------------------------------- */

    private JComponent pageHeader(String title, String subtitle) {
        JPanel p = Ui.vbox();
        JLabel t = Ui.label(title, Font.BOLD, 27f, Theme.TEXT);
        JLabel s = Ui.label(subtitle, Font.PLAIN, 13.5f, Theme.MUTED);
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        s.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(t);
        p.add(Box.createVerticalStrut(4));
        p.add(s);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private JPanel basePage() {
        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(28, 32, 4, 32));
        return page;
    }

    private JComponent activityRow(ActivityEntry e, int width, boolean framed) {
        SoftRow row = new SoftRow(new BorderLayout(12, 0), framed ? Theme.CARD : Theme.FIELD_BG,
                framed ? Theme.BORDER : null);
        row.setBorder(new EmptyBorder(11, 14, 11, 14));
        JPanel dotWrap = new JPanel(new BorderLayout());
        dotWrap.setOpaque(false);
        JPanel dotPad = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 5));
        dotPad.setOpaque(false);
        dotPad.add(new Dot(Theme.kindColor(e.getKind()), 10));
        dotWrap.add(dotPad, BorderLayout.NORTH);
        JLabel time = Ui.label(Fmt.ago(e.getTimestamp()), Font.PLAIN, 12.5f, Theme.MUTED);
        time.setToolTipText(Fmt.full(e.getTimestamp()));
        int textW = Math.max(120, width - 200);
        row.add(dotWrap, BorderLayout.WEST);
        row.add(new WrapText(e.getText(), textW, Theme.font(Font.PLAIN, 13.5f), Theme.TEXT), BorderLayout.CENTER);
        JPanel timeWrap = new JPanel(new BorderLayout());
        timeWrap.setOpaque(false);
        timeWrap.add(time, BorderLayout.NORTH);
        row.add(timeWrap, BorderLayout.EAST);
        return row;
    }

    /* ---------------------------------- overview ---------------------------------- */

    private JComponent buildOverviewPage() {
        JPanel body = Ui.vbox();
        body.add(pageHeader("Overview", "Your profile, key numbers and the latest activity."));
        body.add(Box.createVerticalStrut(18));

        // hero
        Avatar avatar = new Avatar(78);
        JLabel name = Ui.label("", Font.BOLD, 23f, Theme.TEXT);
        JLabel handle = Ui.label("", Font.PLAIN, 14.5f, Theme.ACCENT);
        JLabel bio = Ui.label("", Font.PLAIN, 14f, Theme.MUTED);
        JLabel since = Ui.label("", Font.PLAIN, 12.5f, Theme.MUTED);
        Card hero = new Card(new BorderLayout(20, 0));
        JPanel avWrap = new JPanel(new BorderLayout());
        avWrap.setOpaque(false);
        avWrap.add(avatar, BorderLayout.NORTH);
        JPanel info = Ui.vbox();
        info.add(name);
        info.add(Box.createVerticalStrut(2));
        info.add(handle);
        info.add(Box.createVerticalStrut(10));
        info.add(bio);
        info.add(Box.createVerticalStrut(8));
        info.add(since);
        hero.add(avWrap, BorderLayout.WEST);
        hero.add(info, BorderLayout.CENTER);
        hero.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(hero);
        body.add(Box.createVerticalStrut(14));

        // stats
        StatCard sPosts = new StatCard("Posts", Theme.SKY);
        StatCard sFollowers = new StatCard("Followers", Theme.SUCCESS);
        StatCard sPending = new StatCard("Pending requests", Theme.WARN);
        StatCard sActivity = new StatCard("Activity entries", Theme.ACCENT);
        JPanel stats = new JPanel(new GridLayout(1, 4, 14, 0));
        stats.setOpaque(false);
        stats.add(sPosts);
        stats.add(sFollowers);
        stats.add(sPending);
        stats.add(sActivity);
        stats.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(stats);
        body.add(Box.createVerticalStrut(14));

        // edit profile
        RoundField fDisplay = new RoundField("Display name");
        RoundField fUser = new RoundField("username");
        RoundField fBio = new RoundField("Short bio (max 150 characters)");
        RoundButton save = new RoundButton("Save changes", RoundButton.Kind.PRIMARY);
        Card edit = new Card(new BorderLayout(0, 14));
        edit.add(Ui.label("Edit profile", Font.BOLD, 16f, Theme.TEXT), BorderLayout.NORTH);
        JPanel form = Ui.vbox();
        form.add(Ui.labeled("Display name", fDisplay));
        form.add(Box.createVerticalStrut(10));
        form.add(Ui.labeled("Username", fUser));
        form.add(Box.createVerticalStrut(10));
        form.add(Ui.labeled("Bio", fBio));
        edit.add(form, BorderLayout.CENTER);
        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        south.setOpaque(false);
        south.add(save);
        edit.add(south, BorderLayout.SOUTH);
        Runnable doSave = () -> {
            String err = manager.updateProfile(fDisplay.getText(), fUser.getText(), fBio.getText());
            if (err != null) {
                say(err, false);
                return;
            }
            refreshAll();
            say("Profile updated.", true);
        };
        save.addActionListener(e -> doSave.run());
        fDisplay.addActionListener(e -> doSave.run());
        fUser.addActionListener(e -> doSave.run());
        fBio.addActionListener(e -> doSave.run());

        // recent activity
        JPanel recentBox = Ui.vbox();
        Card recent = new Card(new BorderLayout(0, 12));
        recent.add(Ui.label("Recent activity", Font.BOLD, 16f, Theme.TEXT), BorderLayout.NORTH);
        recent.add(recentBox, BorderLayout.CENTER);

        JPanel lower = new JPanel(new GridLayout(1, 2, 14, 0));
        lower.setOpaque(false);
        lower.add(edit);
        lower.add(recent);
        lower.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(lower);

        pageRefresh.put("OVERVIEW", () -> {
            avatar.set(manager.getProfileDisplayName(), manager.getProfileUsername());
            name.setText(manager.getProfileDisplayName());
            handle.setText("@" + manager.getProfileUsername());
            bio.setText(manager.getProfileBio().isEmpty() ? "No bio yet." : manager.getProfileBio());
            since.setText("Member since " + Fmt.day(manager.getCreatedAt()));
            sPosts.setValue(String.valueOf(manager.getPostCount()));
            sFollowers.setValue(String.valueOf(manager.getFollowerCount()));
            sPending.setValue(String.valueOf(manager.getPendingCount()));
            sActivity.setValue(String.valueOf(manager.getActivityCount()));
            fDisplay.setText(manager.getProfileDisplayName());
            fUser.setText(manager.getProfileUsername());
            fBio.setText(manager.getProfileBio());

            recentBox.removeAll();
            List<ActivityEntry> all = manager.getActivity();
            int shown = 0;
            for (int i = all.size() - 1; i >= 0 && shown < 6; i--, shown++) {
                ActivityEntry a = all.get(i);
                JPanel line = new JPanel(new BorderLayout(10, 0));
                line.setOpaque(false);
                line.setBorder(new EmptyBorder(5, 0, 5, 0));
                JPanel dotWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 5));
                dotWrap.setOpaque(false);
                dotWrap.add(new Dot(Theme.kindColor(a.getKind()), 9));
                JLabel text = Ui.label(a.getText(), Font.PLAIN, 13.5f, Theme.TEXT);
                JLabel ago = Ui.label(Fmt.ago(a.getTimestamp()), Font.PLAIN, 12f, Theme.MUTED);
                line.add(dotWrap, BorderLayout.WEST);
                line.add(text, BorderLayout.CENTER);
                line.add(ago, BorderLayout.EAST);
                line.setAlignmentX(Component.LEFT_ALIGNMENT);
                line.setMaximumSize(new Dimension(Integer.MAX_VALUE, line.getPreferredSize().height));
                recentBox.add(line);
            }
            recentBox.revalidate();
            recentBox.repaint();
        });

        ScrollablePanel holder = new ScrollablePanel(new BorderLayout());
        holder.setBorder(new EmptyBorder(28, 32, 28, 32));
        holder.add(body, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(holder);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        return scroll;
    }

    /* ---------------------------------- posts ---------------------------------- */

    private JComponent buildPostsPage() {
        JPanel page = basePage();
        JPanel top = Ui.vbox();
        top.add(pageHeader("Posts", "Stored in a linked list. Your newest post appears first."));
        top.add(Box.createVerticalStrut(16));

        RoundArea area = new RoundArea("What's on your mind?", 3);
        JLabel counter = Ui.label("0 / 280", Font.PLAIN, 12.5f, Theme.MUTED);
        RoundButton publish = new RoundButton("Publish post", RoundButton.Kind.PRIMARY);
        Card composer = new Card(new BorderLayout(0, 10));
        composer.add(Ui.label("Write a new post", Font.BOLD, 15f, Theme.TEXT), BorderLayout.NORTH);
        composer.add(area, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.add(counter, BorderLayout.WEST);
        bottom.add(publish, BorderLayout.EAST);
        composer.add(bottom, BorderLayout.SOUTH);
        composer.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(composer);
        top.add(Box.createVerticalStrut(20));

        JLabel listTitle = Ui.label("Your posts", Font.BOLD, 17f, Theme.TEXT);
        RoundField search = new RoundField("Search by text or post ID...");
        search.setPreferredSize(new Dimension(320, 40));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(listTitle, BorderLayout.WEST);
        head.add(search, BorderLayout.EAST);
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(head);

        ListView view = new ListView(w -> buildPostRows(w, search.getText().trim()));
        page.add(top, BorderLayout.NORTH);
        page.add(view, BorderLayout.CENTER);

        Ui.onChange(area, () -> {
            int n = area.getText().trim().length();
            counter.setText(n + " / 280");
            counter.setForeground(n > 280 ? Theme.DANGER_DARK : Theme.MUTED);
        });
        Ui.onChange(search, view::refresh);
        publish.addActionListener(e -> {
            String err = manager.addPost(area.getText());
            if (err != null) {
                say(err, false);
                return;
            }
            area.setText("");
            refreshAll();
            say("Post published.", true);
        });

        pageRefresh.put("POSTS", () -> {
            listTitle.setText("Your posts (" + manager.getPostCount() + ")");
            view.refresh();
        });
        return page;
    }

    private List<JComponent> buildPostRows(int width, String query) {
        List<JComponent> rows = new ArrayList<>();
        List<Post> posts = query.isEmpty() ? manager.getPosts() : manager.searchPosts(query);
        if (posts.isEmpty()) {
            rows.add(query.isEmpty()
                    ? Ui.emptyState("No posts yet", "Write your first post in the box above.")
                    : Ui.emptyState("Post not found", "No post matches \"" + query + "\".")); 
            return rows;
        }
        int textW = Math.max(160, width - 250);
        for (int i = posts.size() - 1; i >= 0; i--) {
            Post p = posts.get(i);
            Card card = new Card(new BorderLayout(16, 0));
            card.setBorder(new EmptyBorder(16, 18, 18, 18));
            JPanel left = new JPanel(new BorderLayout());
            left.setOpaque(false);
            left.add(new Pill("#" + p.getId(), Theme.ACCENT_SOFT, Theme.ACCENT_DARK), BorderLayout.NORTH);
            JPanel center = Ui.vbox();
            WrapText text = new WrapText(p.getContent(), textW, Theme.font(Font.PLAIN, 14.5f), Theme.TEXT);
            text.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel meta = Ui.label(Fmt.full(p.getCreatedAt()), Font.PLAIN, 12.5f, Theme.MUTED);
            meta.setAlignmentX(Component.LEFT_ALIGNMENT);
            center.add(text);
            center.add(Box.createVerticalStrut(6));
            center.add(meta);
            RoundButton del = new RoundButton("Delete", RoundButton.Kind.SOFT_DANGER, true);
            int id = p.getId();
            del.addActionListener(e -> {
                if (manager.deletePost(id)) {
                    refreshAll();
                    say("Post #" + id + " deleted. Use Undo to bring it back.", true);
                }
            });
            JPanel right = new JPanel(new BorderLayout());
            right.setOpaque(false);
            right.add(del, BorderLayout.NORTH);
            card.add(left, BorderLayout.WEST);
            card.add(center, BorderLayout.CENTER);
            card.add(right, BorderLayout.EAST);
            rows.add(card);
        }
        return rows;
    }

    /* ---------------------------------- followers ---------------------------------- */

    private JComponent buildFollowersPage() {
        JPanel page = basePage();
        JPanel top = Ui.vbox();
        top.add(pageHeader("Followers", "Stored in a fixed-size array of " + SocialMediaManager.FOLLOWER_CAPACITY
                + " slots."));
        top.add(Box.createVerticalStrut(16));

        RoundField handleField = new RoundField("@username to add");
        RoundButton addBtn = new RoundButton("Add follower", RoundButton.Kind.PRIMARY);
        JLabel capacity = Ui.label("", Font.PLAIN, 12.5f, Theme.MUTED);
        Card add = new Card(new BorderLayout(0, 10));
        add.add(Ui.label("Add a follower", Font.BOLD, 15f, Theme.TEXT), BorderLayout.NORTH);
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.add(handleField, BorderLayout.CENTER);
        row.add(addBtn, BorderLayout.EAST);
        add.add(row, BorderLayout.CENTER);
        add.add(capacity, BorderLayout.SOUTH);
        add.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(add);
        top.add(Box.createVerticalStrut(20));

        JLabel listTitle = Ui.label("Followers", Font.BOLD, 17f, Theme.TEXT);
        RoundField search = new RoundField("Search followers...");
        search.setPreferredSize(new Dimension(320, 40));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(listTitle, BorderLayout.WEST);
        head.add(search, BorderLayout.EAST);
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(head);

        ListView view = new ListView(w -> buildFollowerRows(search.getText().trim()));
        page.add(top, BorderLayout.NORTH);
        page.add(view, BorderLayout.CENTER);

        Ui.onChange(search, view::refresh);
        Runnable doAdd = () -> {
            Result r = manager.addFollower(handleField.getText());
            if (r.ok) {
                handleField.setText("");
                refreshAll();
            }
            say(r.message, r.ok);
        };
        addBtn.addActionListener(e -> doAdd.run());
        handleField.addActionListener(e -> doAdd.run());

        pageRefresh.put("FOLLOWERS", () -> {
            listTitle.setText("Followers (" + manager.getFollowerCount() + ")");
            capacity.setText(manager.getFollowerCount() + " of " + SocialMediaManager.FOLLOWER_CAPACITY + " array slots used");
            view.refresh();
        });
        return page;
    }

    private List<JComponent> buildFollowerRows(String query) {
        List<JComponent> rows = new ArrayList<>();
        List<Follower> list = query.isEmpty() ? manager.getFollowers() : manager.searchFollowers(query);
        if (list.isEmpty()) {
            rows.add(query.isEmpty()
                    ? Ui.emptyState("No followers yet", "Add one above, or process a follow request.")
                    : Ui.emptyState("Follower not found", "Nobody matches \"" + query + "\"."));
            return rows;
        }
        for (Follower f : list) {
            Card card = new Card(new BorderLayout(14, 0));
            card.setBorder(new EmptyBorder(12, 18, 14, 18));
            Avatar av = new Avatar(42);
            av.set(f.getHandle(), f.getHandle());
            JPanel avWrap = new JPanel(new GridBagLayout());
            avWrap.setOpaque(false);
            avWrap.add(av);
            JPanel info = Ui.vbox();
            info.add(Box.createVerticalGlue());
            info.add(Ui.label("@" + f.getHandle(), Font.BOLD, 14.5f, Theme.TEXT));
            info.add(Box.createVerticalStrut(2));
            info.add(Ui.label("Array slot " + (manager.indexOfFollower(f.getHandle()) + 1) + " \u00B7 following since "
                    + Fmt.day(f.getSince()), Font.PLAIN, 12.5f, Theme.MUTED));
            info.add(Box.createVerticalGlue());
            RoundButton rem = new RoundButton("Remove", RoundButton.Kind.SOFT_DANGER, true);
            String handle = f.getHandle();
            rem.addActionListener(e -> {
                Result r = manager.removeFollower(handle);
                refreshAll();
                say(r.message + (r.ok ? " Use Undo to restore." : ""), r.ok);
            });
            JPanel remWrap = new JPanel(new GridBagLayout());
            remWrap.setOpaque(false);
            remWrap.add(rem);
            card.add(avWrap, BorderLayout.WEST);
            card.add(info, BorderLayout.CENTER);
            card.add(remWrap, BorderLayout.EAST);
            rows.add(card);
        }
        return rows;
    }

    /* ---------------------------------- requests ---------------------------------- */

    private JComponent buildRequestsPage() {
        JPanel page = basePage();
        JPanel top = Ui.vbox();
        top.add(pageHeader("Requests", "A FIFO queue: the request that arrived first is processed first."));
        top.add(Box.createVerticalStrut(16));

        SegmentedControl type = new SegmentedControl("Follow", "Message");
        RoundField sender = new RoundField("@sender");
        RoundField detail = new RoundField("Message or note");
        RoundButton enqueue = new RoundButton("Add to queue", RoundButton.Kind.PRIMARY);
        Card form = new Card(new BorderLayout(0, 12));
        form.add(Ui.label("New incoming request", Font.BOLD, 15f, Theme.TEXT), BorderLayout.NORTH);
        JPanel fields = new JPanel(new GridBagLayout());
        fields.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.gridy = 0;
        gc.gridx = 0;
        gc.weightx = 0;
        gc.insets = new Insets(0, 0, 0, 10);
        fields.add(type, gc);
        gc.gridx = 1;
        gc.weightx = 0.35;
        fields.add(sender, gc);
        gc.gridx = 2;
        gc.weightx = 0.65;
        fields.add(detail, gc);
        gc.gridx = 3;
        gc.weightx = 0;
        gc.insets = new Insets(0, 0, 0, 0);
        fields.add(enqueue, gc);
        form.add(fields, BorderLayout.CENTER);
        form.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(form);

        // pending + processed
        JLabel pendingTitle = Ui.label("Pending queue", Font.BOLD, 16f, Theme.TEXT);
        RoundButton process = new RoundButton("Process next", RoundButton.Kind.SOFT, true);
        ListView pendingView = new ListView(w -> buildPendingRows(w));
        Card pendingCard = new Card(new BorderLayout(0, 12));
        JPanel pHead = new JPanel(new BorderLayout());
        pHead.setOpaque(false);
        pHead.add(pendingTitle, BorderLayout.WEST);
        pHead.add(process, BorderLayout.EAST);
        pendingCard.add(pHead, BorderLayout.NORTH);
        pendingCard.add(pendingView, BorderLayout.CENTER);

        JLabel doneTitle = Ui.label("Recently processed", Font.BOLD, 16f, Theme.TEXT);
        ListView doneView = new ListView(w -> buildProcessedRows(w));
        Card doneCard = new Card(new BorderLayout(0, 12));
        JPanel dHead = new JPanel(new BorderLayout());
        dHead.setOpaque(false);
        dHead.add(doneTitle, BorderLayout.WEST);
        dHead.add(Box.createVerticalStrut(30), BorderLayout.EAST);
        doneCard.add(dHead, BorderLayout.NORTH);
        doneCard.add(doneView, BorderLayout.CENTER);

        JPanel lists = new JPanel(new GridLayout(1, 2, 14, 0));
        lists.setOpaque(false);
        lists.add(pendingCard);
        lists.add(doneCard);
        JPanel listsWrap = new JPanel(new BorderLayout());
        listsWrap.setOpaque(false);
        listsWrap.setBorder(new EmptyBorder(6, 0, 14, 0));
        listsWrap.add(lists, BorderLayout.CENTER);

        page.add(top, BorderLayout.NORTH);
        page.add(listsWrap, BorderLayout.CENTER);

        Runnable doEnqueue = () -> {
            RequestType t = RequestType.values()[type.getSelectedIndex()];
            String err = manager.addRequest(sender.getText(), t, detail.getText());
            if (err != null) {
                say(err, false);
                return;
            }
            sender.setText("");
            detail.setText("");
            refreshAll();
            say("Request added to the back of the queue.", true);
        };
        enqueue.addActionListener(e -> doEnqueue.run());
        detail.addActionListener(e -> doEnqueue.run());
        sender.addActionListener(e -> detail.requestFocusInWindow());
        process.addActionListener(e -> {
            Result r = manager.processNextRequest();
            refreshAll();
            say(r.message, r.ok);
        });

        pageRefresh.put("REQUESTS", () -> {
            pendingTitle.setText("Pending queue (" + manager.getPendingCount() + ")");
            process.setEnabled(manager.getPendingCount() > 0);
            doneTitle.setText("Recently processed (" + manager.getProcessed().size() + ")");
            pendingView.refresh();
            doneView.refresh();
        });
        return page;
    }

    private List<JComponent> buildPendingRows(int width) {
        List<JComponent> rows = new ArrayList<>();
        List<Request> pending = manager.getPending();
        if (pending.isEmpty()) {
            rows.add(Ui.emptyState("Queue is empty", "New requests will wait here."));
            return rows;
        }
        int textW = Math.max(120, width - 40);
        int pos = 1;
        for (Request r : pending) {
            boolean next = pos == 1;
            SoftRow row = new SoftRow(new BorderLayout(0, 6), next ? Theme.ACCENT_SOFT : Theme.FIELD_BG,
                    next ? Theme.ACCENT : null);
            JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            head.setOpaque(false);
            head.add(new Pill(r.getType().name(), r.getType() == RequestType.FOLLOW ? Theme.SUCCESS : Theme.SKY, Color.WHITE));
            head.add(Ui.label("@" + r.getSender(), Font.BOLD, 13.5f, Theme.TEXT));
            head.add(new Pill(next ? "NEXT UP" : "#" + pos + " in line", next ? Theme.ACCENT : Theme.BORDER,
                    next ? Color.WHITE : Theme.MUTED));
            JPanel body = Ui.vbox();
            WrapText t = new WrapText(r.getDetail(), textW, Theme.font(Font.PLAIN, 13.5f), Theme.TEXT);
            t.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel meta = Ui.label("Request #" + r.getId() + " \u00B7 " + Fmt.ago(r.getCreatedAt()), Font.PLAIN, 12f, Theme.MUTED);
            meta.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(t);
            body.add(Box.createVerticalStrut(4));
            body.add(meta);
            row.add(head, BorderLayout.NORTH);
            row.add(body, BorderLayout.CENTER);
            rows.add(row);
            pos++;
        }
        return rows;
    }

    private List<JComponent> buildProcessedRows(int width) {
        List<JComponent> rows = new ArrayList<>();
        List<Request> done = manager.getProcessed();
        if (done.isEmpty()) {
            rows.add(Ui.emptyState("Nothing processed yet", "Processed requests show up here."));
            return rows;
        }
        int textW = Math.max(120, width - 40);
        for (int i = done.size() - 1; i >= 0; i--) {
            Request r = done.get(i);
            SoftRow row = new SoftRow(new BorderLayout(0, 6), Theme.FIELD_BG, null);
            JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            head.setOpaque(false);
            head.add(new Pill(r.getType().name(), Theme.BORDER_STRONG, Theme.TEXT));
            head.add(Ui.label("@" + r.getSender(), Font.BOLD, 13.5f, Theme.TEXT));
            JPanel body = Ui.vbox();
            WrapText t = new WrapText(r.getDetail(), textW, Theme.font(Font.PLAIN, 13.5f), Theme.MUTED);
            t.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel meta = Ui.label("Request #" + r.getId() + " \u00B7 processed " + Fmt.ago(r.getProcessedAt()),
                    Font.PLAIN, 12f, Theme.MUTED);
            meta.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(t);
            body.add(Box.createVerticalStrut(4));
            body.add(meta);
            row.add(head, BorderLayout.NORTH);
            row.add(body, BorderLayout.CENTER);
            rows.add(row);
        }
        return rows;
    }

    /* ---------------------------------- activity ---------------------------------- */

    private JComponent buildActivityPage() {
        JPanel page = basePage();
        JLabel subtitle = Ui.label("", Font.PLAIN, 13.5f, Theme.MUTED);
        JPanel titleBox = Ui.vbox();
        JLabel title = Ui.label("Activity", Font.BOLD, 27f, Theme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(4));
        titleBox.add(subtitle);
        RoundButton clear = new RoundButton("Clear history", RoundButton.Kind.SOFT_DANGER, true);
        JPanel clearWrap = new JPanel(new GridBagLayout());
        clearWrap.setOpaque(false);
        clearWrap.add(clear);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(new EmptyBorder(0, 0, 6, 0));
        head.add(titleBox, BorderLayout.WEST);
        head.add(clearWrap, BorderLayout.EAST);

        ListView view = new ListView(w -> {
            List<JComponent> rows = new ArrayList<>();
            List<ActivityEntry> all = manager.getActivity();
            if (all.isEmpty()) {
                rows.add(Ui.emptyState("No activity recorded", "Everything you do in this profile is logged here."));
                return rows;
            }
            int shown = 0;
            for (int i = all.size() - 1; i >= 0 && shown < MAX_ACTIVITY_ROWS; i--, shown++) {
                rows.add(activityRow(all.get(i), w, true));
            }
            return rows;
        });
        page.add(head, BorderLayout.NORTH);
        page.add(view, BorderLayout.CENTER);

        clear.addActionListener(e -> {
            boolean yes = ConfirmDialog.ask(this, "Clear activity history",
                    "This permanently removes the recorded activity of this profile. Posts, followers and requests are not affected.",
                    "Clear history");
            if (yes) {
                manager.clearActivity();
                refreshAll();
                say("Activity history cleared.", true);
            }
        });

        pageRefresh.put("ACTIVITY", () -> {
            subtitle.setText(manager.getActivityCount() + " events saved with this profile (latest "
                    + SocialMediaManager.MAX_ACTIVITY + " are kept).");
            view.refresh();
        });
        return page;
    }
}

/* ======================================================================================
 *  DIALOGS
 * ==================================================================================== */

final class ConfirmDialog {
    private ConfirmDialog() {
    }

    static boolean ask(Component parent, String title, String message, String confirmLabel) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog d = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] result = {false};

        JPanel root = new JPanel(new BorderLayout(0, 18));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(24, 26, 22, 26));
        root.add(Ui.label(title, Font.BOLD, 18f, Theme.TEXT), BorderLayout.NORTH);
        root.add(new WrapText(message, 360, Theme.font(Font.PLAIN, 14f), Theme.MUTED), BorderLayout.CENTER);

        RoundButton cancel = new RoundButton("Cancel", RoundButton.Kind.SECONDARY);
        RoundButton yes = new RoundButton(confirmLabel, RoundButton.Kind.DANGER);
        cancel.addActionListener(e -> d.dispose());
        yes.addActionListener(e -> {
            result[0] = true;
            d.dispose();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(yes);
        root.add(buttons, BorderLayout.SOUTH);

        d.setContentPane(root);
        d.setResizable(false);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
        return result[0];
    }
}

/** Startup / "switch profile" window: pick a saved profile or create a new one. */
class ProfileChooser extends JDialog {
    private final ProfileStore store;
    private final String openUsername;
    private SocialMediaManager result;
    private final Toast toast = new Toast();
    private final ListView view;

    private ProfileChooser(Frame owner, ProfileStore store, String openUsername) {
        super(owner, "Profiles", true);
        this.store = store;
        this.openUsername = openUsername;

        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(26, 30, 6, 30));

        JPanel head = Ui.vbox();
        JLabel title = Ui.label(openUsername == null ? "Welcome back" : "Switch profile", Font.BOLD, 26f, Theme.TEXT);
        JLabel sub = Ui.label("Each profile keeps its own posts, followers, requests and activity history.",
                Font.PLAIN, 13.5f, Theme.MUTED);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        head.add(title);
        head.add(Box.createVerticalStrut(4));
        head.add(sub);
        root.add(head, BorderLayout.NORTH);

        view = new ListView(this::buildRows);
        root.add(view, BorderLayout.CENTER);

        // create form
        RoundField display = new RoundField("Display name");
        RoundField user = new RoundField("username");
        RoundField bio = new RoundField("Short bio (optional)");
        RoundButton create = new RoundButton("Create & open", RoundButton.Kind.PRIMARY);
        Card form = new Card(new BorderLayout(0, 12));
        form.add(Ui.label("Create a new profile", Font.BOLD, 15f, Theme.TEXT), BorderLayout.NORTH);
        JPanel grid = new JPanel(new GridLayout(1, 2, 10, 0));
        grid.setOpaque(false);
        grid.add(display);
        grid.add(user);
        JPanel fields = Ui.vbox();
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        bio.setAlignmentX(Component.LEFT_ALIGNMENT);
        bio.setMaximumSize(new Dimension(Integer.MAX_VALUE, bio.getPreferredSize().height));
        fields.add(grid);
        fields.add(Box.createVerticalStrut(10));
        fields.add(bio);
        form.add(fields, BorderLayout.CENTER);
        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        south.setOpaque(false);
        south.add(create);
        form.add(south, BorderLayout.SOUTH);

        Runnable doCreate = () -> {
            String err = SocialMediaManager.validateDisplayName(display.getText());
            if (err == null) err = SocialMediaManager.validateHandle(user.getText());
            if (err == null) err = SocialMediaManager.validateBio(bio.getText());
            if (err != null) {
                toast.show(err, false);
                return;
            }
            String handle = SocialMediaManager.normalizeHandle(user.getText());
            if (store.exists(handle)) {
                toast.show("A profile with the username @" + handle + " already exists.", false);
                return;
            }
            SocialMediaManager m = new SocialMediaManager(store.fileFor(handle), display.getText(), handle, bio.getText());
            String saveErr = m.save();
            if (saveErr != null) {
                toast.show(saveErr, false);
                return;
            }
            result = m;
            dispose();
        };
        create.addActionListener(e -> doCreate.run());
        bio.addActionListener(e -> doCreate.run());

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.add(form, BorderLayout.CENTER);
        bottom.add(toast, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);

        setContentPane(root);
        setSize(680, 780);
        setMinimumSize(new Dimension(560, 640));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                view.refresh();
            }
        });
    }

    static SocialMediaManager choose(Frame owner, ProfileStore store, String openUsername) {
        ProfileChooser d = new ProfileChooser(owner, store, openUsername);
        d.setVisible(true);
        return d.result;
    }

    private List<JComponent> buildRows(int width) {
        List<JComponent> rows = new ArrayList<>();
        List<ProfileSummary> list = store.list();
        if (list.isEmpty()) {
            rows.add(Ui.emptyState("No saved profiles yet", "Create your first profile below."));
            return rows;
        }
        for (ProfileSummary s : list) {
            boolean current = s.username.equals(openUsername);
            Card card = new Card(new BorderLayout(14, 0));
            card.setBorder(new EmptyBorder(14, 18, 16, 18));
            Avatar av = new Avatar(48);
            av.set(s.displayName, s.username);
            JPanel avWrap = new JPanel(new GridBagLayout());
            avWrap.setOpaque(false);
            avWrap.add(av);
            JPanel info = Ui.vbox();
            info.add(Box.createVerticalGlue());
            info.add(Ui.label(s.displayName, Font.BOLD, 15f, Theme.TEXT));
            info.add(Box.createVerticalStrut(2));
            info.add(Ui.label("@" + s.username + " \u00B7 " + s.posts + " posts \u00B7 " + s.followers + " followers",
                    Font.PLAIN, 12.5f, Theme.MUTED));
            info.add(Box.createVerticalStrut(2));
            info.add(Ui.label("Last used " + Fmt.ago(s.lastModified), Font.PLAIN, 12f, Theme.MUTED));
            info.add(Box.createVerticalGlue());

            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            actions.setOpaque(false);
            if (current) {
                actions.add(new Pill("OPEN NOW", Theme.ACCENT_SOFT, Theme.ACCENT_DARK));
            } else {
                RoundButton open = new RoundButton("Open", RoundButton.Kind.PRIMARY, true);
                RoundButton del = new RoundButton("Delete", RoundButton.Kind.SOFT_DANGER, true);
                open.addActionListener(e -> open(s.username));
                del.addActionListener(e -> {
                    boolean yes = ConfirmDialog.ask(this, "Delete profile",
                            "Delete @" + s.username + " and everything stored in it (posts, followers, requests and activity)? This cannot be undone.",
                            "Delete profile");
                    if (yes) {
                        store.delete(s.username);
                        view.refresh();
                        toast.show("Profile @" + s.username + " deleted.", true);
                    }
                });
                actions.add(open);
                actions.add(del);
            }
            JPanel actionWrap = new JPanel(new GridBagLayout());
            actionWrap.setOpaque(false);
            actionWrap.add(actions);

            card.add(avWrap, BorderLayout.WEST);
            card.add(info, BorderLayout.CENTER);
            card.add(actionWrap, BorderLayout.EAST);
            rows.add(card);
        }
        return rows;
    }

    private void open(String username) {
        try {
            result = SocialMediaManager.load(store.fileFor(username));
            dispose();
        } catch (IOException ex) {
            toast.show("Could not open @" + username + ": " + ex.getMessage(), false);
        }
    }
}
