import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine().trim();
            
            if (input.isEmpty()) {
                continue;
            }

            List<String> inputParts = parseArguments(input);
            if (inputParts.isEmpty()) {
                continue;
            }

            String command = inputParts.get(0);

            if (command.equals("exit")) {
                break;
            } 
            else if (command.equals("pwd")) {
                System.out.println(System.getProperty("user.dir"));
            }
            else if (command.equals("cd")) {
                String targetPath = inputParts.size() > 1 ? inputParts.get(1) : System.getenv("HOME");
                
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
                for (int i = 1; i < inputParts.size(); i++) {
                    sb.append(inputParts.get(i));
                    if (i < inputParts.size() - 1) {
                        sb.append(" ");
                    }
                }
                System.out.println(sb.toString());
            } 
            else if (command.equals("type")) {
                if (inputParts.size() < 2) {
                    continue;
                }
                String commandToCheck = inputParts.get(1);
                
                if (commandToCheck.equals("echo") || commandToCheck.equals("exit") || commandToCheck.equals("type") || commandToCheck.equals("pwd") || commandToCheck.equals("cd")) {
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
                    ProcessBuilder pb = new ProcessBuilder(inputParts);
                    pb.directory(new File(System.getProperty("user.dir")));
                    pb.inheritIO(); 
                    Process process = pb.start();
                    process.waitFor();
                } else {
                    System.out.println(command + ": command not found");
                }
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