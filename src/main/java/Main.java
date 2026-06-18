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
    private static PrintStream originalOut;

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        originalOut = System.out;

        while (true) {
            System.setOut(originalOut);
            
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

            if (inputParts.contains("|")) {
                executePipeline(inputParts);
                continue;
            }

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
                if (!file.isAbsolute()) {
                    file = new File(System.getProperty("user.dir"), redirectFile);
                }
                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                fileOut = new PrintStream(new FileOutputStream(file, shouldAppend));
                System.setOut(fileOut);
            } else if (redirectErrIndex != -1) {
                commandParts = new ArrayList<>(inputParts.subList(0, redirectErrIndex));
                File file = new File(redirectErrFile);
                if (!file.isAbsolute()) {
                    file = new File(System.getProperty("user.dir"), redirectErrFile);
                }
                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                if (!file.exists()) {
                    file.createNewFile();
                }
            }

            if (commandParts.isEmpty()) {
                if (fileOut != null) fileOut.close();
                continue;
            }

            executeCommand(commandParts, isBackground);

            if (fileOut != null) {
                fileOut.close();
            }
        }
    }

    private static void executeCommand(List<String> commandParts, boolean isBackground) throws Exception {
        String command = commandParts.get(0);

        if (command.equals("exit")) {
            System.exit(0);
        } 
        else if (command.equals("jobs")) {
            PrintStream currentOut = System.out;
            System.setOut(originalOut);
            int totalJobs = activeJobs.size();
            List<BackgroundJob> toRemove = new ArrayList<>();
            
            for (int i = 0; i < totalJobs; i++) {
                BackgroundJob job = activeJobs.get(i);
                String marker = " ";
                
                if (i == totalJobs - 1) {
                    marker = "+";
                } else if (i == totalJobs - 2) {
                    marker = "-";
                }
                
                if (!job.process.isAlive()) {
                    String statusFormatted = String.format("%-24s", "Done");
                    System.out.println("[" + job.id + "]" + marker + "  " + statusFormatted + job.command);
                    toRemove.add(job);
                } else {
                    String statusFormatted = String.format("%-24s", "Running");
                    System.out.println("[" + job.id + "]" + marker + "  " + statusFormatted + job.command + " &");
                }
            }
            activeJobs.removeAll(toRemove);
            System.setOut(currentOut);
        }
        else if (command.equals("pwd")) {
            System.out.println(System.getProperty("user.dir"));
        }
        else if (command.equals("cd")) {
            String targetPath = commandParts.size() > 1 ? commandParts.get(1) : System.getenv("HOME");
            
            if (targetPath.equals("~")) {
                targetPath = System.getenv("HOME");
            } else if (targetPath.startsWith("~/")) {
                targetPath = System.getenv("HOME") + targetPath.substring(1);
            }
            
            File targetDir = new File(targetPath);
            if (!targetDir.isAbsolute()) {
                targetDir = new File(System.getProperty("user.dir"), targetPath);
            }
            
            try {
                targetDir = targetDir.getCanonicalFile();
                if (targetDir.exists() && targetDir.isDirectory()) {
                    System.setProperty("user.dir", targetDir.getAbsolutePath());
                } else {
                    System.out.println("cd: " + targetPath + ": No such file or directory");
                }
            } catch (Exception e) {
                System.out.println("cd: " + targetPath + ": No such file or directory");
            }
        }
        else if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < commandParts.size(); i++) {
                sb.append(commandParts.get(i));
                if (i < commandParts.size() - 1) {
                    sb.append(" ");
                }
            }
            System.out.println(sb.toString());
        } 
        else if (command.equals("type")) {
            if (commandParts.size() < 2) {
                return;
            }
            String commandToCheck = commandParts.get(1);
            
            if (commandToCheck.equals("echo") || commandToCheck.equals("exit") || commandToCheck.equals("type") || commandToCheck.equals("pwd") || commandToCheck.equals("cd") || commandToCheck.equals("jobs")) {
                System.out.println(commandToCheck + " is a shell builtin");
            } else {
                String pathDir = getPathCommand(commandToCheck);
                if (pathDir != null) {
                    System.out.println(commandToCheck + " is " + pathDir);
                } else {
                    System.out.println(commandToCheck + ": not found");
                }
            }
        } 
        else {
            String executablePath = getPathCommand(command);
            if (executablePath != null) {
                ProcessBuilder pb = new ProcessBuilder(commandParts);
                pb.directory(new File(System.getProperty("user.dir")));
                
                if (System.out == originalOut) {
                    pb.inheritIO();
                } else {
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                }
                
                Process process = pb.start();
                if (isBackground) {
                    System.setOut(originalOut);
                    int assignedJobId = 1;
                    while (true) {
                        boolean idInUse = false;
                        for (BackgroundJob job : activeJobs) {
                            if (job.id == assignedJobId) {
                                idInUse = true;
                                break;
                            }
                        }
                        if (!idInUse) {
                            break;
                        }
                        assignedJobId++;
                    }
                    
                    System.out.println("[" + assignedJobId + "] " + process.pid());
                    
                    StringBuilder fullCmd = new StringBuilder();
                    for (int i = 0; i < commandParts.size(); i++) {
                        fullCmd.append(commandParts.get(i));
                        if (i < commandParts.size() - 1) fullCmd.append(" ");
                    }
                    activeJobs.add(new BackgroundJob(assignedJobId, process.pid(), fullCmd.toString(), process));
                } else {
                    process.waitFor();
                }
            } else {
                System.out.println(command + ": command not found");
            }
        }
    }

    private static void executePipeline(List<String> inputParts) throws Exception {
        List<List<String>> commands = new ArrayList<>();
        List<String> currentCmd = new ArrayList<>();
        for (String part : inputParts) {
            if (part.equals("|")) {
                commands.add(currentCmd);
                currentCmd = new ArrayList<>();
            } else {
                currentCmd.add(part);
            }
        }
        commands.add(currentCmd);

        InputStream currentIn = null;

        for (int i = 0; i < commands.size(); i++) {
            List<String> cmdParts = commands.get(i);
            if (cmdParts.isEmpty()) continue;

            boolean isLast = (i == commands.size() - 1);
            String cmdName = cmdParts.get(0);
            boolean isBuiltIn = cmdName.equals("echo") || cmdName.equals("exit") || cmdName.equals("type") || cmdName.equals("pwd") || cmdName.equals("cd") || cmdName.equals("jobs");

            ByteArrayOutputStream builtInOutput = null;
            PrintStream prevOut = System.out;

            if (isBuiltIn) {
                builtInOutput = new ByteArrayOutputStream();
                System.setOut(new PrintStream(builtInOutput));
                executeCommand(cmdParts, false);
                System.setOut(prevOut);
                
                if (!isLast) {
                    currentIn = new ByteArrayInputStream(builtInOutput.toByteArray());
                } else {
                    originalOut.write(builtInOutput.toByteArray());
                    originalOut.flush();
                }
            } else {
                String exePath = getPathCommand(cmdName);
                if (exePath == null) {
                    System.out.println(cmdName + ": command not found");
                    return;
                }

                ProcessBuilder pb = new ProcessBuilder(cmdParts);
                pb.directory(new File(System.getProperty("user.dir")));

                if (currentIn != null) {
                    pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                } else {
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                }

                if (isLast) {
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                }
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);

                Process process = pb.start();

                if (currentIn != null) {
                    try (OutputStream os = process.getOutputStream()) {
                        currentIn.transferTo(os);
                    }
                }

                if (!isLast) {
                    byte[] outputBytes = process.getInputStream().readAllBytes();
                    currentIn = new ByteArrayInputStream(outputBytes);
                }
                process.waitFor();
            }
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