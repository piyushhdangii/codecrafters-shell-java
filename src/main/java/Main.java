import java.io.File;
import java.io.FileOutputStream;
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

            // --- Fixed Pipeline Handling ---
            int pipeIndex = -1;
            for (int i = 0; i < inputParts.size(); i++) {
                if (inputParts.get(i).equals("|")) {
                    pipeIndex = i;
                    break;
                }
            }

            if (pipeIndex != -1) {
                List<String> cmd1Parts = new ArrayList<>(inputParts.subList(0, pipeIndex));
                List<String> cmd2Parts = new ArrayList<>(inputParts.subList(pipeIndex + 1, inputParts.size()));

                if (!cmd1Parts.isEmpty() && !cmd2Parts.isEmpty()) {
                    // Resolve absolute paths for the executables using your helper method
                    String exe1 = getPathCommand(cmd1Parts.get(0));
                    String exe2 = getPathCommand(cmd2Parts.get(0));

                    if (exe1 != null && exe2 != null) {
                        cmd1Parts.set(0, exe1);
                        cmd2Parts.set(0, exe2);

                        ProcessBuilder pb1 = new ProcessBuilder(cmd1Parts);
                        ProcessBuilder pb2 = new ProcessBuilder(cmd2Parts);

                        pb1.directory(new File(System.getProperty("user.dir")));
                        pb2.directory(new File(System.getProperty("user.dir")));

                        // Direct stderr to the parent terminal so error tracking works cleanly
                        pb1.redirectError(ProcessBuilder.Redirect.INHERIT);
                        pb2.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        pb2.redirectError(ProcessBuilder.Redirect.INHERIT);

                        try {
                            List<Process> pipeline = ProcessBuilder.startPipeline(List.of(pb1, pb2));
                            // Wait for the final process in the pipeline to terminate
                            pipeline.get(pipeline.size() - 1).waitFor();
                        } catch (Exception e) {
                            System.setOut(originalOut);
                            e.printStackTrace();
                        }
                    } else {
                        System.setOut(originalOut);
                        if (exe1 == null) System.out.println(cmd1Parts.get(0) + ": command not found");
                        else System.out.println(cmd2Parts.get(0) + ": command not found");
                    }
                }
                continue;
            }
            // --------------------------------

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

            String command = commandParts.get(0);

            if (command.equals("exit")) {
                if (fileOut != null) fileOut.close();
                break;
            } 
            else if (command.equals("jobs")) {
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
                        System.setOut(originalOut);
                        System.out.println("cd: " + targetPath + ": No such file or directory");
                    }
                } catch (Exception e) {
                    System.setOut(originalOut);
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
                    if (fileOut != null) fileOut.close();
                    continue;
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
                    
                    if (redirectIndex != -1) {
                        File file = new File(redirectFile);
                        if (!file.isAbsolute()) {
                            file = new File(System.getProperty("user.dir"), redirectFile);
                        }
                        if (shouldAppend) {
                            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(file));
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.to(file));
                        }
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    } else if (redirectErrIndex != -1) {
                        File file = new File(redirectErrFile);
                        if (!file.isAbsolute()) {
                            file = new File(System.getProperty("user.dir"), redirectErrFile);
                        }
                        if (shouldAppendErr) {
                            pb.redirectError(ProcessBuilder.Redirect.appendTo(file));
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.to(file));
                        }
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
                    System.setOut(originalOut);
                    System.out.println(command + ": command not found");
                }
            }

            if (fileOut != null) {
                fileOut.close();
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