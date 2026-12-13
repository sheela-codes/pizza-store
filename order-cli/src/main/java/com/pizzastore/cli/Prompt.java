package com.pizzastore.cli;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

/**
 * Asks the customer questions and reads the answers. A wrong answer is explained and the question asked again.
 * Takes any Scanner, so tests can feed scripted answers.
 */
public class Prompt {

    /** The input ended (Ctrl-D, or the end of a test script). */
    public static class EndOfInput extends RuntimeException { }

    private final Scanner in;
    private final PrintStream out;

    public Prompt(Scanner in, PrintStream out) {
        this.in = in;
        this.out = out;
    }

    public void say(String text) {
        out.println(text);
    }

    /** Asks a question and returns the trimmed answer (possibly empty). */
    public String ask(String question) {
        out.print(question + " ");
        out.flush();
        if (!in.hasNextLine()) {
            throw new EndOfInput();
        }
        return in.nextLine().trim();
    }

    /** Shows numbered options and returns the chosen number, 1..n, or 0 when zeroLabel is given and chosen. */
    public int choose(String title, List<String> options, String zeroLabel) {
        out.println(title);
        for (int i = 0; i < options.size(); i++) {
            out.println("  " + (i + 1) + ". " + options.get(i));
        }
        if (zeroLabel != null) {
            out.println("  0. " + zeroLabel);
        }
        int lowest = zeroLabel != null ? 0 : 1;
        while (true) {
            String answer = ask("Choose:");
            try {
                int choice = Integer.parseInt(answer);
                if (choice >= lowest && choice <= options.size()) {
                    return choice;
                }
            } catch (NumberFormatException ignored) {
                // fall through to the hint
            }
            out.println("Please choose a number from the list.");
        }
    }

    /** Reads several numbers from 1..max, separated by commas or spaces; an empty answer means none. */
    public List<Integer> chooseMany(String question, int max) {
        while (true) {
            String answer = ask(question);
            if (answer.isEmpty()) {
                return List.of();
            }
            List<Integer> chosen = parseNumbers(answer, max);
            if (chosen != null) {
                return chosen;
            }
            out.println("Please enter numbers from 1 to " + max + ", for example: 1, 7");
        }
    }

    /** Like chooseMany, but an empty answer keeps the current choice (returns null) and 0 means none. */
    public List<Integer> chooseManyOrKeep(String question, int max) {
        while (true) {
            String answer = ask(question);
            if (answer.isEmpty()) {
                return null;
            }
            if (answer.equals("0")) {
                return List.of();
            }
            List<Integer> chosen = parseNumbers(answer, max);
            if (chosen != null) {
                return chosen;
            }
            out.println("Please enter numbers from 1 to " + max + ", 0 for none, or press Enter to keep them.");
        }
    }

    /** "1, 7" or "1 7" -> [1, 7]; null if any part is not a number from 1 to max. */
    private static List<Integer> parseNumbers(String answer, int max) {
        Set<Integer> chosen = new LinkedHashSet<>();
        for (String part : answer.split("[,\\s]+")) {
            try {
                int number = Integer.parseInt(part);
                if (number < 1 || number > max) {
                    return null;
                }
                chosen.add(number);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new ArrayList<>(chosen);
    }

    /** Reads a whole number in [min, max]; an empty answer gives the default. */
    public int number(String question, int min, int max, int defaultValue) {
        while (true) {
            String answer = ask(question);
            if (answer.isEmpty()) {
                return defaultValue;
            }
            try {
                int value = Integer.parseInt(answer);
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // fall through to the hint
            }
            out.println("Please enter a number from " + min + " to " + max + ".");
        }
    }

    public boolean yes(String question) {
        return ask(question + " (y/n)").toLowerCase().startsWith("y");
    }
}
