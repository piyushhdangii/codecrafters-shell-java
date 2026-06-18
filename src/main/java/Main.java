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

            if (input.equals("exit")) {
                break;
            } 
            else if (input.equals("pwd")) {
                System.out.println(System.getProperty("user.dir"));
            }
            else if (input.startsWith("cd ")) {
                String targetPath = input.substring(3).trim();
                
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
                        System.out.println("cd: " + input.substring(3).trim() + ": No such file or directory");
                    }
                } catch (Exception e) {
                    System.out.println("cd: " + input.substring(3).trim() + ": No such file or directory");
                }
            }
            else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));
            } 
            else if (input.startsWith("type ")) {
                String commandToCheck = input.substring(5);
                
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
                String[] inputParts = input.split(" ");
                String command = inputParts[0];
                String executablePath = getPathCommand(command);
                
                if (executablePath != null) {
                    List<String> commandArgs = new ArrayList<>();
                    commandArgs.add(command);
                    for (int i = 1; i < inputParts.length; i++) {
                        commandArgs.add(inputParts[i]);
                    }
                    
                    ProcessBuilder pb = new ProcessBuilder(commandArgs);
                    pb.directory(new File(System.getProperty("user.dir")));
                    pb.inheritIO(); 
                    Process process = pb.start();
                    process.waitFor();
                } else {
                    System.out.println(input + ": command not found");
                }
            }
        }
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