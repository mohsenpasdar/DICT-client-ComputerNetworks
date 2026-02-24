# Dictionary App — Architecture & Wiring (src)

This document explains how the code under `src/` is structured, how the pieces interact, and what the runtime flow is supposed to be.

> **High level:** This is a Java Swing desktop client for the **DICT protocol** (RFC 2229-style dictionary servers, e.g., `dict.org`).
>
> The code is organized into three layers:
>
> - **UI (`ui`)**: Swing screens and view models.
> - **Network (`net`)**: DICT protocol client (socket, request/response parsing).
> - **Model (`model`)**: Small immutable-ish data classes passed between layers.

---

## Package map

```
ca.yorku.eecs3214.dict
├─ model
│  ├─ Database
│  ├─ Definition
│  └─ MatchingStrategy
├─ net
│  ├─ DictionaryConnection
│  ├─ Status
│  ├─ DictStringParser
│  └─ DictConnectionException
└─ ui
   ├─ DictionaryMain
   ├─ WordSearchField
   └─ DefinitionTableModel
```

---

## Layer responsibilities

### 1) `model` (data objects)
These classes are **plain objects** with almost no logic. They’re used as:
- Return types from the network layer (`DictionaryConnection`).
- Inputs/outputs for UI models (`ComboBoxModel`, `TableModel`).

#### `Database`
- Represents a named dictionary database on the server.
- Fields:
  - `name` (identity): what you send in DICT commands.
  - `description`: what you show to the user.
- Two special constants used by DICT:
  - `DATABASE_ANY` = `*` (“Any database”)
  - `DATABASE_FIRST_MATCH` = `!` (“First database with a match”)

**Equality/identity:** based on `name` only.

#### `MatchingStrategy`
- Represents a server-supported “MATCH” strategy, like `prefix`.
- Fields: `name`, `description`.

**Equality/identity:** based on `name` only.

#### `Definition`
- Represents one definition result returned by the server.
- Fields:
  - `word`: the queried word
  - `databaseName`: which database produced this definition
  - `definition`: a multi-line string
- `setDefinition` normalizes whitespace at ends of lines:
  - Removes trailing spaces/tabs before `\n`.
- `appendDefinition` supports building the definition as lines arrive from the server.

---

### 2) `net` (DICT protocol client)
This package is meant to:
- Open a TCP connection to a DICT server (default port 2628).
- Send DICT commands (`SHOW DB`, `SHOW STRAT`, `MATCH`, `DEFINE`, `QUIT`).
- Read and validate server status codes.
- Parse returned text into model objects.

> In your current codebase, **`DictionaryConnection` contains TODOs** (not implemented yet). The UI is wired assuming it works.

#### `DictConnectionException`
A custom checked exception used anywhere the connection/protocol parsing fails.

#### `Status`
A small parser/utility representing one DICT status line.

- A DICT status line looks like:
  - `250 ok`
  - `552 no match`
- `Status.readStatus(BufferedReader)` reads a line and parses:
  - `statusCode` (100–599)
  - `details` (remaining text)
- Also classifies into “status type” by integer division (`statusCode / 100`):
  - 1xx preliminary
  - 2xx completion (success)
  - 3xx intermediate
  - 4xx transient negative
  - 5xx permanent negative

This is typically used in `DictionaryConnection` to:
- Validate “expected” replies (e.g., you asked for a list, you should get the right start and end codes).
- Detect errors (`isNegativeReply`).

#### `DictStringParser`
Splits a DICT server output line into “atoms” similar to shell tokenization:
- Words split on whitespace.
- **Quoted sections** are kept together (spaces inside quotes are preserved).

Example idea:
- Input: `"gcide" "The Collaborative International Dictionary of English"`
- Output atoms: `[gcide, The Collaborative International Dictionary of English]`

This is useful because DICT server responses often contain quoted strings.

#### `DictionaryConnection`
This is the main API the UI uses.

Public surface:
- Constructors:
  - `DictionaryConnection(String host, int port)`
  - `DictionaryConnection(String host)` (defaults to port 2628)
- `close()` to send `QUIT` and close the socket.
- Query methods:
  - `Map<String, Database> getDatabaseList()`
  - `Set<MatchingStrategy> getStrategyList()`
  - `Set<String> getMatchList(String pattern, MatchingStrategy strategy, Database database)`
  - `Collection<Definition> getDefinitions(String word, Database database)`

Threading/locking:
- All public methods are marked `synchronized`.
  - The intent: if multiple UI background tasks share one connection, only one request/response sequence runs at a time.

**Expected (intended) internal behavior (not shown yet due to TODOs):**
- Maintain a `Socket`, `BufferedReader` (server input), and `PrintWriter` or `BufferedWriter` (server output).
- On connect:
  - Read server greeting (`220 ...` typically).
- For each command:
  - Send a line terminating with CRLF.
  - Read status lines using `Status.readStatus(...)`.
  - If a multi-line body is expected, read lines until the DICT terminator (`.` on its own line) and/or until receiving the final completion code.
  - Build `Database`, `MatchingStrategy`, `Definition` objects.

---

### 3) `ui` (Swing application)
The UI package creates the window and coordinates:
- connection management (connect/disconnect)
- background tasks (SwingWorker)
- data binding (combo box / table models)

#### `DictionaryMain` (the “controller” + main window)
`DictionaryMain` extends `JFrame` and effectively acts as:
- the **top-level UI** (window layout)
- the **app controller/mediator** between UI widgets and the network layer

Key fields:
- `DictionaryConnection connection;` (network client)
- `String serverName = "dict.org";` (default host)

UI models:
- `DefaultComboBoxModel<Database> databaseModel`
- `DefaultComboBoxModel<MatchingStrategy> strategyModel`
- `DefinitionTableModel definitionModel`

UI widgets:
- `WordSearchField wordSearchField` (editable combo box with suggestions)
- `JTable definitionTable` (shows results)

Layout:
- **North**: Search bar (word field + Search button)
- **Center**: Scrollable table of definitions
- **South**: Options panel (Database combo, Strategy combo, Disconnect button)

Lifecycle wiring:
- `main(...)` schedules creation on the Swing Event Dispatch Thread:
  - creates `DictionaryMain`
  - `setVisible(true)`
  - calls `establishConnection()`
- Window closing listener calls `connection.close()`.

##### `establishConnection()`
This method is the “reset state + connect + fetch capabilities” workflow.

Steps:
1. If a connection exists, close it.
2. Reset UI state:
   - clear definitions and table
   - reset database/strategy models
   - reset the word search field
   - preload special databases (`*` and `!`)
3. Ask user for server name (host or `host:port`) via `JOptionPane.showInputDialog`.
4. Create a `DictionaryConnection`.
5. Populate combo boxes:
   - `connection.getDatabaseList()` → add each `Database` to `databaseModel`
   - `connection.getStrategyList()` → add each `MatchingStrategy` to `strategyModel`
   - selects `prefix` strategy by default if present
6. Focus the word field.

Errors:
- catches `DictConnectionException` and calls `handleException`.

##### `showDefinitions()`
Triggered by clicking **Search** (and also set as default button).

It runs a `SwingWorker<Collection<Definition>, Void>`:
- **doInBackground**:
  - reads the selected/typed word from `wordSearchField`
  - calls `connection.getDefinitions(word, selectedDatabase)`
- **done**:
  - updates `definitionModel.populateDefinitions(...)`
  - adjusts each row height to fit multi-line text in the Definition column
  - if an exception happened, it calls `handleException(e.getCause())`

Why SwingWorker?
- Network I/O must not run on the Swing event thread or the UI freezes.

##### `getMatchList(String word)`
Called by `WordSearchField`.
- Forwards to `connection.getMatchList(pattern, selectedStrategy, selectedDatabase)`.

##### `handleException(Throwable ex)`
- Shows a dialog.
- Calls `establishConnection()` to force a reconnect / reset.

---

#### `WordSearchField` (editable combobox + suggestion engine)
This is an editable `JComboBox<String>` specialized for:
- letting the user type freely
- showing suggestion dropdowns as they type

How it works:
- It is `editable` and uses a `JTextField` editor.
- It attaches a `DocumentListener` to the text field.
- On every insert/remove/change:
  - it calls `showSuggestions()`.

##### `showSuggestions()`
- Reads current typed string.
- Clears previous suggestions.
- If empty, stops.
- Starts a `SwingWorker<Set<String>, String>`:
  - **doInBackground**:
    - create a set with the typed word itself
    - call `main.getMatchList(word)` to add server matches
  - **done**:
    - if the text changed since the worker started, ignore results (prevents stale suggestions)
    - populate the combo model with matches
    - show popup only if there’s more than one suggestion

Important interaction:
- `WordSearchField` doesn’t talk to the network directly.
- It talks to `DictionaryMain`, which talks to `DictionaryConnection`.

This keeps dependency direction clean: UI widgets → main controller → network.

---

#### `DefinitionTableModel` (table data adapter)
Extends `AbstractTableModel`.

- Holds `List<Definition> definitionList`.
- Presents 3 columns to the JTable:
  1. Word
  2. Database
  3. Definition (multi-line text)

`populateDefinitions(Collection<Definition>)`:
- clears current list
- adds all new ones
- calls `fireTableDataChanged()` so JTable repaint/refreshes.

---

## End-to-end runtime flows

### Flow A: App startup and capability discovery
1. `DictionaryMain.main()` creates the window and calls `establishConnection()`.
2. `establishConnection()` constructs `DictionaryConnection(host, port)`.
3. `DictionaryConnection` (intended) opens socket, reads greeting status.
4. UI calls:
   - `getDatabaseList()` → fills Database dropdown
   - `getStrategyList()` → fills Strategy dropdown

### Flow B: Typing a word (suggestions)
1. User types in `WordSearchField`.
2. `DocumentListener` triggers `showSuggestions()`.
3. Background worker calls `DictionaryMain.getMatchList(typed)`.
4. `DictionaryMain.getMatchList` calls `DictionaryConnection.getMatchList(...)`.
5. Results populate the combobox dropdown.

### Flow C: Searching definitions
1. User clicks Search or presses Enter.
2. `DictionaryMain.showDefinitions()` starts a background worker.
3. Worker calls `DictionaryConnection.getDefinitions(word, database)`.
4. UI updates `DefinitionTableModel` and the table displays results.

### Flow D: Disconnect / reconnect
1. User clicks Disconnect.
2. `establishConnection()` closes current connection, clears state, prompts for server again.

### Flow E: Exit
1. Window closing event triggers `connection.close()`.

---

## Dependency direction (who knows about whom)

- `model` depends only on Java base libraries.
- `net` depends on `model` (returns `Database`, `Definition`, `MatchingStrategy`).
- `ui` depends on both `model` and `net`.

So the dependency graph is:

```
model  <-  net  <-  ui
```

This is a good separation: UI doesn’t parse network protocol; network doesn’t know about Swing.

---

## Notes about the current code state

- The UI is complete and assumes a working DICT client.
- `DictionaryConnection` is currently incomplete (methods are TODO). Once implemented, everything else is already wired to use it.
- The `.java~` file in `net` (`DictionaryConnection.java~`) looks like an editor backup and is not part of the normal build.

---

## “What would `DictionaryConnection` do?” (conceptual outline)

To make the app fully functional, `DictionaryConnection` would implement roughly:

- **Connect:** Open socket → read greeting (`220`) → maybe set mode.
- **SHOW DB:**
  - send `SHOW DB`
  - parse each returned database line into `Database(name, description)`
  - stop when completion status received
- **SHOW STRAT:**
  - send `SHOW STRAT`
  - parse each returned strategy line into `MatchingStrategy(name, description)`
- **MATCH:**
  - send `MATCH <db> <strategy> <pattern>`
  - parse word list results
- **DEFINE:**
  - send `DEFINE <db> <word>`
  - parse one or more definition blocks into `Definition` objects
- **QUIT:**
  - send `QUIT` and close streams/socket

If you want, I can add a second document that lists common DICT status codes you’d handle (e.g., “no match”, “no definitions”, etc.) and where they occur.

