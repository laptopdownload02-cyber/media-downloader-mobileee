import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;

/** Source syntax parse without Android SDK. This is deliberately not a typecheck. */
public class ParseJava {
    public static void main(String[] args) throws Exception {
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null)throw new IllegalStateException("Compiler module unavailable");
        List<File> java=new ArrayList<>();
        for(String dir:args)try(var paths=Files.walk(Path.of(dir))){
            paths.filter(p->p.toString().endsWith(".java")).forEach(p->java.add(p.toFile()));
        }
        DiagnosticCollector<JavaFileObject> diagnostics=new DiagnosticCollector<>();
        try(StandardJavaFileManager manager=compiler.getStandardFileManager(diagnostics,null,null)){
            var task=(JavacTask)compiler.getTask(null,manager,diagnostics,List.of("-proc:none","-source","17"),null,manager.getJavaFileObjectsFromFiles(java));
            task.parse();
        }
        boolean bad=false;
        for(var diagnostic:diagnostics.getDiagnostics())if(diagnostic.getKind()==Diagnostic.Kind.ERROR){System.err.println(diagnostic);bad=true;}
        if(bad)throw new IllegalStateException("Java parse failed");
        System.out.println(java.size()+" Java files parsed (syntax only)");
    }
}
