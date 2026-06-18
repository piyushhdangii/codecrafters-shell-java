import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    static class BackgroundJob {
        int id;
        long pid;
        String command;
        Process process;

        BackgroundJob(int id, long pid, String command, Process process) {
            this.id = id;
            this.pid = pid;
            this.command = command;
            this.process = process;
        }
    }

    private static final List<BackgroundJob> activeJobs = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        PrintStream originalOut = System.out;
        InputStream originalIn = System.in;

        while (true) {
            System.setOut(originalOut);
            System.setErr(System.err);
            
            int checkJobsCount = activeJobs.size();
            List<BackgroundJob> reapedJobs = new ArrayList<>();
            for (int i = 0; i < checkJobsCount; i++) {
                BackgroundJob job = activeJobs.get(i);
                if (!job.process.isAlive()) {
                    String marker = " ";
                    if (i == checkJobsCount - 1) {
                        marker = "+";
                    } else if (i == checkJobsCount - 2) {
                        marker = "-";
                    }
                    String statusFormatted = String.format("%-24s", "Done");
                    System.out.println("[" + job.id + "]" + marker + "  " + statusFormatted + job.command);
                    reapedJobs.add(job);
                }
            }
            activeJobs.removeAll(reapedJobs);

            System.setOut(originalOut);
            System.out.print("$ ");
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            
            if (input.isEmpty()) {
                continue;
            }

            List<String> inputParts = parseArguments(input);
            if (inputParts.isEmpty()) {
                continue;
            }

            boolean isBackground = false;
            if (inputParts.get(inputParts.size() - 1).equals("&")) {
                isBackground = true;
                inputParts.remove(inputParts.size() - 1);
            }

            if (inputParts.isEmpty()) {
                continue;
            }

            // --- Robust Pipeline Parsing ---
            List<List<String>> pipelineCommands = new ArrayList<>();
            List<String> currentCmd = new ArrayList<>();
            for (String part : inputParts) {
                if (part.equals("|")) {
                    if (!currentCmd.isEmpty()) {
                        pipelineCommands.add(currentCmd);
                        currentCmd = new ArrayList<>();
                    }
                } else {
                    currentCmd.add(part);
                }
            }
            if (!currentCmd.isEmpty()) {
                pipelineCommands.add(currentCmd);
            }

            if (pipelineCommands.size() > 1) {
                executePipeline(pipelineCommands, originalOut, originalIn);
                continue;
            }

            handleSingleCommand(inputParts, originalOut, isBackground);
        }
    }

    private static void executePipeline(List<List<String>> commands, PrintStream originalOut, InputStream originalIn) throws Exception {
        byte[] currentInputBytes = new byte[0];

        for (int i = 0; i < commands.size(); i++) {
            List<String> cmdParts = commands.get(i);
            String command = cmdParts.get(0);
            boolean isLast = (i == commands.size() - 1);

            ByteArrayOutputStream segmentOut = new ByteArrayOutputStream();
            PrintStream psOut = isLast ? originalOut : new PrintStream(segmentOut, true);

            if (isBuiltin(command)) {
                // Execute Built-in sequentially
                executeBuiltin(cmdParts, psOut, new ByteArrayInputStream(currentInputBytes));
                psOut.flush();
            } else {
                // Execute External Binary safely
                String exePath = getPathCommand(command);
                if (exePath == null) {
                    System.err.println(command + ": command not found");
                } else {
                    cmdParts.set(0, exePath);
                    ProcessBuilder pb = new ProcessBuilder(cmdParts);
                    pb.directory(new File(System.getProperty("user.dir")));

                    if (isLast) {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);

                    Process p = pb.start();

                    // Safely write the previous pipe sequence's bytes into process stdin
                    if (currentInputBytes.length > 0) {
                        try (OutputStream os = p.getOutputStream()) {
                            os.write(currentInputBytes);
                            os.flush();
                        }
                    } else {
                        p.getOutputStream().close();
                    }

                    // If it's not the last command, capture its output into memory buffer
                    if (!isLast) {
                        try (InputStream is = p.getInputStream()) {
                            byte[] buffer = new byte[1024];
                            int read;
                            while ((read = is.read(buffer)) != -1) {
                                segmentOut.write(buffer, 0, read);
                            }
                        }
                    }

                    p.waitFor();
                }
            }

            if (!isLast) {
                currentInputBytes = segmentOut.toByteArray();
            }
        }
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo") || command.equals("exit") || command.equals("type") || 
               command.equals("pwd") || command.equals("cd") || command.equals("jobs");
    }

    private static void executeBuiltin(List<String> commandParts, PrintStream out, InputStream in) throws Exception {
        String command = commandParts.get(0);
        if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < commandParts.size(); i++) {
                sb.append(commandParts.get(i));
                if (i < commandParts.size() - 1) {
                    sb.append(" ");
                }
            }
            out.println(sb.toString());
        } 
        else if (command.equals("type")) {
            if (commandParts.size() < 2) return;
            String commandToCheck = commandParts.get(1);
            if (isBuiltin(commandToCheck)) {
                out.println(commandToCheck + " is a shell builtin");
            } else {
                String pathDir = getPathCommand(commandToCheck);
                if (pathDir != null) {
                    out.println(commandToCheck + " is " + pathDir);
                } else {
                    out.println(commandToCheck + ": not found");
                }
            }
        }
        else if (command.equals("pwd")) {
            out.println(System.getProperty("user.dir"));
        }
        else if (command.equals("cd")) {
            String targetPath = commandParts.size() > 1 ? commandParts.get(1) : System.getenv("HOME");
            if (targetPath.equals("~")) targetPath = System.getenv("HOME");
            else if (targetPath.startsWith("~/")) targetPath = System.getenv("HOME") + targetPath.substring(1);
            
            File targetDir = new File(targetPath);
            if (!targetDir.isAbsolute()) targetDir = new File(System.getProperty("user.dir"), targetPath);
            
            try {
                targetDir = targetDir.getCanonicalFile();
                if (targetDir.exists() && targetDir.isDirectory()) {
                    System.setProperty("user.dir", targetDir.getAbsolutePath());
                } else {
                    out.println("cd: " + targetPath + ": No such file or directory");
                }
            } catch (Exception e) {
                out.println("cd: " + targetPath + ": No such file or directory");
            }
        }
    }

    private static void handleSingleCommand(List<String> inputParts, PrintStream originalOut, boolean isBackground) throws Exception {
        String redirectFile = null;
        String redirectErrFile = null;
        int redirectIndex = -1;
        int redirectErrIndex = -1;
        boolean shouldAppend = false;
        boolean shouldAppendErr = false;

        for (int i = 0; i < inputParts.size(); i++) {
            String part = inputParts.get(i);
            if (part.equals(">") || part.equals("1>")) {
                if (i + 1 < inputParts.size()) {
                    redirectFile = inputParts.get(i + 1);
                    redirectIndex = i;
                    shouldAppend = false;
                    break;
                }
            } else if (part.equals(">>") || part.equals("1>>")) {
                if (i + 1 < inputParts.size()) {
                    redirectFile = inputParts.get(i + 1);
                    redirectIndex = i;
                    shouldAppend = true;
                    break;
                }
            } else if (part.equals("2>")) {
                if (i + 1 < inputParts.size()) {
                    redirectErrFile = inputParts.get(i + 1);
                    redirectErrIndex = i;
                    shouldAppendErr = false;
                    break;
                }
            } else if (part.equals("2>>")) {
                if (i + 1 < inputParts.size()) {
                    redirectErrFile = inputParts.get(i + 1);
                    redirectErrIndex = i;
                    shouldAppendErr = true;
                    break;
                }
            }
        }

        List<String> commandParts = inputParts;
        PrintStream fileOut = null;

        if (redirectIndex != -1) {
            commandParts = new ArrayList<>(inputParts.subList(0, redirectIndex));
            File file = new File(redirectFile);
            if (!file.isAbsolute()) file = new File(System.getProperty("user.dir"), redirectFile);
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            fileOut = new PrintStream(new FileOutputStream(file, shouldAppend));
            System.setOut(fileOut);
        } else if (redirectErrIndex != -1) {
            commandParts = new ArrayList<>(inputParts.subList(0, redirectErrIndex));
            File file = new File(redirectErrFile);
            if (!file.isAbsolute()) file = new File(System.getProperty("user.dir"), redirectErrFile);
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            if (!file.exists()) file.createNewFile();
        }

        if (commandParts.isEmpty()) {
            if (fileOut != null) fileOut.close();
            return;
        }

        String command = commandParts.get(0);

        if (command.equals("exit")) {
            if (fileOut != null) fileOut.close();
            System.exit(0);
        } 
        else if (isBuiltin(command)) {
            executeBuiltin(commandParts, System.out, System.in);
        } 
        else {
            String executablePath = getPathCommand(command);
            if (executablePath != null) {
                ProcessBuilder pb = new ProcessBuilder(commandParts);
                pb.directory(new File(System.getProperty("user.dir")));
                
                if (redirectIndex != -1) {
                    File file = new File(redirectFile);
                    if (!file.isAbsolute()) file = new File(System.getProperty("user.dir"), redirectFile);
                    pb.redirectOutput(shouldAppend ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                } else if (redirectErrIndex != -1) {
                    File file = new File(redirectErrFile);
                    if (!file.isAbsolute()) file = new File(System.getProperty("user.dir"), redirectErrFile);
                    pb.redirectError(shouldAppendErr ? ProcessBuilder.Redirect.appendTo(file) : ProcessBuilder.Redirect.to(file));
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                } else {
                    pb.inheritIO();
                }
                
                Process process = pb.start();
                if (isBackground) {
                    System.setOut(originalOut);
                    int assignedJobId = 1;
                    while (true) {
                        boolean idInUse = false;
                        for (BackgroundJob job : activeJobs) {
                            if (job.id == assignedJobId) { idInUse = true; break; }
                        }
                        if (!idInUse) break;
                        assignedJobId++;
                    }
                    System.out.println("[" + assignedJobId + "] " + process.pid());
                    StringBuilder fullCmd = new StringBuilder();
                    for (int i = 0; i < commandParts.size(); i++) {
                        fullCmd.append(commandParts.get(i)).append(i < commandParts.size() - 1 ? " " : "");
                    }
                    activeJobs.add(new BackgroundJob(assignedJobId, process.pid(), fullCmd.toString(), process));
                } else {
                    process.waitFor();
                }
            } else {
                System.setOut(originalOut);
                System.out.println(command + ": command not found");
            }
        }

        if (fileOut != null) {
            fileOut.close();
        }
    }

    private static List<String> parseArguments(String input) {
        List<String> list = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean hasContent = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (c == '\\' && !inSingleQuotes) {
                if (inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        char nextChar = input.charAt(i + 1);
                        if (nextChar == '"' || nextChar == '\\' || nextChar == '$' || nextChar == '`') {
                            currentArg.append(nextChar);
                            i++;
                        } else {
                            currentArg.append(c);
                        }
                        hasContent = true;
                    } else {
                        currentArg.append(c);
                        hasContent = true;
                    }
                } else {
                    if (i + 1 < input.length()) {
                        i++;
                        currentArg.append(input.charAt(i));
                        hasContent = true;
                    }
                }
            } else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                hasContent = true;
            } else if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                hasContent = true;
            } else if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
                if (currentArg.length() > 0 || hasContent) {
                    list.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasContent = false;
                }
            } else {
                currentArg.append(c);
                hasContent = true;
            }
        }

        if (currentArg.length() > 0 || hasContent) {
            list.add(currentArg.toString());
        }

        return list;
    }

    private static String getPathCommand(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] directories = pathEnv.split(File.pathSeparator);
            for (String dir : directories) {
                File file = new File(dir, command);
                if (file.exists() && file.canExecute()) {
                    return file.getAbsolutePath();
                }
            }
        }
        return null;
    }
}