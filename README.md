# Social Media Account Management System

A desktop **Java Swing** application for managing social media accounts, engineered with custom hand-written data structures, local `.smp` backup persistence, and **MySQL (JDBC)** integration.

Developed as a **Data Structures Course Project (BSSE 3rd Semester)** by **Huzaifa Shakir** & **Bilal Amin**.

---

## Key Features

* **Multi-Profile Workspace:** Create, open, switch, and delete multiple independent user profiles via the startup profile chooser, with automatic migration for legacy `social_media_state.txt` files.
* **Overview Dashboard:** Real-time metrics (Posts, Followers, Pending Requests, Activity Entries), profile summary card, inline profile editor, and recent activity feed.
* **Post Management:** Publish, search (by keyword or `#ID`), view newest-first, and delete posts (up to 280 characters).
* **Follower Directory:** Add, search, and remove followers with fixed-capacity slot tracking (max 100 slots).
* **Request Queue:** Enqueue `FOLLOW` and `MESSAGE` requests and process them in strict FIFO order. Processing a `FOLLOW` request automatically adds the sender to the follower array.
* **Undo System:** Reverse recent actions—including posts, followers, requests, and profile updates—from the sidebar or with **`Ctrl+Z`**.
* **Activity Log:** Automatically records up to 500 timestamped events per profile with a clear-history option.
* **Dual Persistence & Fallback:** Saves every change to **MySQL** (`social_media_db`) and writes an atomic local backup inside `sm_data/`. Gracefully falls back to local `.smp` files if MySQL is unavailable.

---

## Data Structures Implemented

| Module | Data Structure | Class / Implementation | Notes |
| --- | --- | --- | --- |
| Followers | Fixed-Size Array | `Follower[]` in `SocialMediaManager` | Capacity of 100; linear search |
| Posts | Singly Linked List | `PostLinkedList` | Tail pointer for O(1) insertion |
| Activity Log | Singly Linked List | `ActivityLog` | Rolling limit of 500 entries |
| Pending Requests | FIFO Queue (Linked) | `RequestQueue` | `enqueue`, `dequeue`, `enqueueFront`, `removeById` |
| Undo History | LIFO Stack (Linked) | `ActionStack` | `push`, `pop`, `peek` |

---

## Technology Stack

* **Language:** Java (JDK 8+)
* **UI Framework:** Java Swing (`Graphics2D` custom components)
* **Database:** MySQL (via XAMPP / phpMyAdmin)
* **Connectivity:** JDBC (`mysql-connector-j`)
* **IDE:** NetBeans

---

## Project Structure

```text
SocialMedia_Account_Management_System/
├── Database/
│   └── social_media_db.sql
├── nbproject/
├── sm_data/
├── src/
├── Instructions.txt
├── manifest.mf
└── README.md
```

---

## Quick Start

1. **Database Setup:** Start MySQL, create a database named `social_media_db`, and import `Database/social_media_db.sql`.
2. **Library Configuration:** Open the project in NetBeans and add `mysql-connector-j` to **Project Properties → Libraries**.
3. **Run:** Execute the main class `socialmedia_account_management_system.SocialMedia_Account_Management_System`.

> For detailed step-by-step installation, configuration, and troubleshooting, see [`Instructions.txt`](Instructions.txt).

---

## Authors

* **Huzaifa Shakir**
* **Bilal Amin**