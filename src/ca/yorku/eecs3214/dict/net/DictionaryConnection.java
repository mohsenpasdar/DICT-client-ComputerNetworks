package ca.yorku.eecs3214.dict.net;

import ca.yorku.eecs3214.dict.model.Database;
import ca.yorku.eecs3214.dict.model.Definition;
import ca.yorku.eecs3214.dict.model.MatchingStrategy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.*;

public class DictionaryConnection {

    private static final int DEFAULT_PORT = 2628;
    private Socket dictSocket;
    private PrintWriter out;
    private BufferedReader in;

    /**
     * Establishes a new connection with a DICT server using an explicit host and port number, and handles initial
     * welcome messages. This constructor does not send any request for additional data.
     *
     * @param host Name of the host where the DICT server is running
     * @param port Port number used by the DICT server
     * @throws DictConnectionException If the host does not exist, the connection can't be established, or the welcome
     *                                 messages are not successful.
     */
    public DictionaryConnection(String host, int port) throws DictConnectionException {

        // TODO Add your code here
        try {
            dictSocket = new Socket(host, port);
            out = new PrintWriter(dictSocket.getOutputStream(), true);
            in = new BufferedReader(new InputStreamReader(dictSocket.getInputStream()));

            Status status = Status.readStatus(in);
            System.out.println("DICT welcome: " + status.getStatusCode() + " " + status.getDetails());
            if (status.getStatusCode() != 220) {
                throw new DictConnectionException(
                        "Unexpected welcome from " + host + ":" + port + " -> "
                                + status.getStatusCode() + " " + status.getDetails()
                );
            }
        } catch (IOException e) {
            if (dictSocket != null) {
                try {
                    dictSocket.close();
                } catch (IOException ignored) {
                    // Ignore
                }
            }
            throw new DictConnectionException("Unable to connect to the server", e);
        } catch (DictConnectionException e) {
            if (dictSocket != null) {
                try {
                    dictSocket.close();
                } catch (IOException ignored) {
                    // Ignore
                }
            }
            throw e;
        }
    }

    /**
     * Establishes a new connection with a DICT server using an explicit host, with the default DICT port number, and
     * handles initial welcome messages.
     *
     * @param host Name of the host where the DICT server is running
     * @throws DictConnectionException If the host does not exist, the connection can't be established, or the welcome
     *                                 messages are not successful.
     */
    public DictionaryConnection(String host) throws DictConnectionException {
        this(host, DEFAULT_PORT);
    }

    /**
     * Sends the final QUIT message, waits for its reply, and closes the connection with the server. This function
     * ignores any exception that may happen while sending the message, receiving its reply, or closing the connection.
     */
    public synchronized void close() {

        // TODO Add your code here
        try {
            if (out != null) {
                out.println("QUIT");
            }

            if (in != null) {
                Status status = Status.readStatus(in);
                System.out.println("DICT quit: " + status.getStatusCode() + " " + status.getDetails());
            }
        } catch (Exception ignored) {
            // Ignore

        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (IOException ignored) {
                // Ignore
            }

            if (out != null) {
                out.close();
            }

            try {
                if (dictSocket != null) {
                    dictSocket.close();
                }
            } catch (IOException ignored) {
                // Ignore
            }

            in = null;
            out = null;
            dictSocket = null;
        }
    }
        /**
     * Requests and retrieves a map of database name to an equivalent database object for all valid databases used in
     * the server.
     *
     * @return A map linking database names to Database objects for all databases supported by the server, or an empty
     * map if no databases are available.
     * @throws DictConnectionException If the connection is interrupted or the messages don't match their expected
     *                                 value.
     */
    public synchronized Map<String, Database> getDatabaseList() throws DictConnectionException {
        Map<String, Database> databaseMap = new HashMap<>();

        // TODO Add your code here
        if (out == null || in == null || dictSocket == null || dictSocket.isClosed()) {
            throw new DictConnectionException("Connection is closed");
        }

        out.println("SHOW DB");

        Status s1 = Status.readStatus(in);
        System.out.println("DICT show db: " + s1.getStatusCode() + " " + s1.getDetails());

        if (s1.getStatusType() == Status.PERMANENT_NEGATIVE_REPLY) {
            return databaseMap;
        }

        if (s1.getStatusType() != Status.PRELIMINARY_REPLY) {
            throw new DictConnectionException(
                "Unexpected response to SHOW DB -> "
                    + s1.getStatusCode() + " " + s1.getDetails()
            );
        }

        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals(".")) {
                    break;
                } else {
                    List<String> atoms = DictStringParser.splitAtoms(line);
                    if (atoms.size() >= 2) {
                        String name = atoms.getFirst();
                        String description = String.join(" ", atoms.subList(1, atoms.size()));
                        databaseMap.put(name, new Database(name, description));
                    }
                }
            }
        } catch (IOException e) {
            throw new DictConnectionException("Error while reading from the server", e);
        }

        Status s2 = Status.readStatus(in);
        System.out.println("DICT show db end: " + s2.getStatusCode() + " " + s2.getDetails());
        if (s2.getStatusType() != Status.COMPLETION_REPLY) {
            throw new DictConnectionException(
                "Unexpected end of SHOW DB: "
                    + s2.getStatusCode() + " " + s2.getDetails()
            );
        }

        return databaseMap;
    }

    /**
     * Requests and retrieves a list of all valid matching strategies supported by the server. Matching strategies are
     * used in getMatchList() to identify how to suggest words that match a specific pattern. For example, the "prefix"
     * strategy suggests words that start with a specific pattern.
     *
     * @return A set of MatchingStrategy objects supported by the server, or an empty set if no strategies are
     * supported.
     * @throws DictConnectionException If the connection was interrupted or the messages don't match their expected
     *                                 value.
     */
    public synchronized Set<MatchingStrategy> getStrategyList() throws DictConnectionException {
        Set<MatchingStrategy> set = new LinkedHashSet<>();

        // TODO Add your code here
        if (out == null || in == null || dictSocket == null || dictSocket.isClosed()) {
            throw new DictConnectionException("Connection is closed");
        }

        out.println("SHOW STRAT");

        Status s1 = Status.readStatus(in);
        System.out.println("DICT show strat: " + s1.getStatusCode() + " " + s1.getDetails());

        if (s1.getStatusType() == Status.PERMANENT_NEGATIVE_REPLY) {
            return set;
        }

        if (s1.getStatusType() != Status.PRELIMINARY_REPLY) {
            throw new DictConnectionException(
                "Unexpected response to SHOW STRAT -> "
                    + s1.getStatusCode() + " " + s1.getDetails()
            );
        }

        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals(".")) {
                    break;
                } else {
                    List<String> atoms = DictStringParser.splitAtoms(line);
                    if (atoms.size() >= 2) {
                        String name = atoms.getFirst();
                        String description = String.join(" ", atoms.subList(1, atoms.size()));
                        set.add(new MatchingStrategy(name, description));
                    }
                }
            }
        } catch (IOException e) {
            throw new DictConnectionException("Error while reading from the server", e);
        }

        Status s2 = Status.readStatus(in);
        System.out.println("DICT show strat end: " + s2.getStatusCode() + " " + s2.getDetails());
        if (s2.getStatusType() != Status.COMPLETION_REPLY) {
            throw new DictConnectionException(
                "Unexpected end of SHOW STRAT: "
                    + s2.getStatusCode() + " " + s2.getDetails()
            );
        }

        return set;
    }

    /**
     * Requests and retrieves a list of matches for a specific word pattern.
     *
     * @param pattern  The pattern to use to identify word matches.
     * @param strategy The strategy to be used to compare the list of matches.
     * @param database The database where matches are to be found. Special databases like Database.DATABASE_ANY or
     *                 Database.DATABASE_FIRST_MATCH are supported.
     * @return A set of word matches returned by the server based on the word pattern, or an empty set if no matches
     * were found.
     * @throws DictConnectionException If the connection was interrupted, the messages don't match their expected value,
     *                                 or the database or strategy are not supported by the server.
     */
    public synchronized Set<String> getMatchList(String pattern, MatchingStrategy strategy, Database database) throws DictConnectionException {
        Set<String> set = new LinkedHashSet<>();

        // TODO Add your code here
        if (pattern == null || strategy == null || database == null) {
            throw new IllegalArgumentException("Pattern, strategy, and database cannot be null");
        }

        if (out == null || in == null || dictSocket == null || dictSocket.isClosed()) {
            throw new DictConnectionException("Connection is closed");
        }

        String safePattern = pattern.trim()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");

        if (safePattern.isEmpty()) {
            return set;
        }

        out.println("MATCH " + database.getName() + " " + strategy.getName() + " \"" + safePattern + "\"");

        Status s1 = Status.readStatus(in);
        System.out.println("DICT match: " + s1.getStatusCode() + " " + s1.getDetails());

        if (s1.getStatusCode() == 550) {
            throw new DictConnectionException("Database not supported: " + database.getName());
        }

        if (s1.getStatusCode() == 551) {
            throw new DictConnectionException("Strategy not supported: " + strategy.getName());
        }

        if (s1.getStatusCode() == 552) {
            // No match
            return set;
        }

        if (s1.getStatusCode() != 152) {
            throw new DictConnectionException(
                "Unexpected response to MATCH -> "
                    + s1.getStatusCode() + " " + s1.getDetails()
            );
        }

        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals(".")) {
                    break;
                } else {
                    List<String> atoms = DictStringParser.splitAtoms(line);
                    if (atoms.size() >= 2) {
                        String word = atoms.get(1);
                        set.add(word);
                    }
                }
            }
        } catch (IOException e) {
            throw new DictConnectionException("Error while reading from the server", e);
        }

        Status s2 = Status.readStatus(in);
        System.out.println("DICT match end: " + s2.getStatusCode() + " " + s2.getDetails());
        if (s2.getStatusType() != Status.COMPLETION_REPLY) {
            throw new DictConnectionException(
                "Unexpected end of MATCH: "
                    + s2.getStatusCode() + " " + s2.getDetails()
            );
        }

        return set;
    }

    /**
     * Requests and retrieves all definitions for a specific word.
     *
     * @param word     The word whose definition is to be retrieved.
     * @param database The database to be used to retrieve the definition. Special databases like Database.DATABASE_ANY
     *                 or Database.DATABASE_FIRST_MATCH are supported.
     * @return A collection of Definition objects containing all definitions returned by the server, or an empty
     * collection if no definitions were available.
     * @throws DictConnectionException If the connection was interrupted, the messages don't match their expected value,
     *                                 or the database is not supported by the server.
     */
    public synchronized Collection<Definition> getDefinitions(String word, Database database) throws DictConnectionException {
        Collection<Definition> set = new ArrayList<>();

        // TODO Add your code here
        if (word == null || database == null) {
            throw new IllegalArgumentException("Word and database cannot be null");
        }

        if (out == null || in == null || dictSocket == null || dictSocket.isClosed()) {
            throw new DictConnectionException("Connection is closed");
        }

        String safeWord = word.trim()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");

        if (safeWord.isEmpty()) {
            return set;
        }

        out.println("DEFINE " + database.getName() + " \"" + safeWord + "\"");

        Status s1 = Status.readStatus(in);
        System.out.println("DICT define: " + s1.getStatusCode() + " " + s1.getDetails());

        if (s1.getStatusCode() == 550) {
            throw new DictConnectionException("Database not supported: " + database.getName());
        }

        if (s1.getStatusCode() == 552) {
            // No definition
            return set;
        }

        if (s1.getStatusType() != Status.PRELIMINARY_REPLY)  {
            throw new DictConnectionException(
                "Unexpected response to DEFINE -> "
                    + s1.getStatusCode() + " " + s1.getDetails()
            );
        }

        Status next = Status.readStatus(in);
        while (next.getStatusCode() == 151) {
            List<String> atoms = DictStringParser.splitAtoms(next.getDetails());
            if (atoms.size() < 2) {
                throw new DictConnectionException("Malformed 151 response: " + next.getDetails());
            }

            Definition definition = new Definition(atoms.get(0), atoms.get(1));

            StringBuilder definitionBody = new StringBuilder();
            try {
                String line;
                boolean reachedTerminator = false;
                while ((line = in.readLine()) != null) {
                    if (line.equals(".")) {
                        reachedTerminator = true;
                        break;
                    }
                    if (!definitionBody.isEmpty()) {
                        definitionBody.append('\n');
                    }
                    definitionBody.append(line);
                }

                if (!reachedTerminator) {
                    throw new DictConnectionException("Definition block terminated unexpectedly");
                }
            } catch (IOException e) {
                throw new DictConnectionException("Error while reading definition block", e);
            }

            definition.setDefinition(definitionBody.toString());
            set.add(definition);

            next = Status.readStatus(in);
        }

        System.out.println("DICT define end: " + next.getStatusCode() + " " + next.getDetails());
        if (next.getStatusType() != Status.COMPLETION_REPLY) {
            throw new DictConnectionException(
                "Unexpected end of DEFINE: "
                    + next.getStatusCode() + " " + next.getDetails()
            );
        }

        return set;
    }
}
