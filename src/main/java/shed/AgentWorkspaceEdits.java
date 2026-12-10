package shed;

import java.net.URI;
import java.nio.file.Path;
import java.util.*;

/**
 * Checks a language-server edit (rename, code action) before Shed applies it while an agent has control:
 * every file must be inside the approved project and allowed by the project policy, and creating, moving or
 * deleting files needs the files permission as well as edit.
 */
final class AgentWorkspaceEdits {
    private AgentWorkspaceEdits(){}

    /** Null when the edit may be applied, otherwise the reason it may not. */
    static String denied(List<LspClient.WorkspaceEditOperation> operations,Path root,java.util.function.Predicate<AgentUiPermission> permitted){
        if(!permitted.test(AgentUiPermission.EDIT))return "The agent may not edit files in this session";
        if(root==null)return "No project is open";
        Path project=root.toAbsolutePath().normalize();var policy=AgentWorkbenchUi.projectPolicy();
        for(var operation:operations){
            var uris=new ArrayList<String>();
            if(operation.getKind()==LspClient.WorkspaceEditOperation.Kind.TEXT_EDIT){if(operation.getTextEdit()!=null)uris.add(operation.getTextEdit().getUri());}
            else{
                if(!permitted.test(AgentUiPermission.FILES))return "Creating, moving or deleting files needs the files permission";
                uris.add(operation.getUri());uris.add(operation.getOldUri());uris.add(operation.getNewUri());
            }
            for(String uri:uris){
                if(uri==null)continue;
                Path path;
                try{path=Path.of(URI.create(uri)).toAbsolutePath().normalize();}catch(RuntimeException invalid){return "The edit names a file Shed cannot check";}
                if(!path.startsWith(project))return "The edit changes a file outside the project: "+path.getFileName();
                try{policy.checkPath(project.relativize(path),AgentPolicy.Capability.APPLY);}catch(WorkspaceApiException blocked){return "The edit changes a protected file: "+project.relativize(path);}
            }
        }
        return null;
    }

    /** Null when an agent may create, rename or delete these project paths, otherwise the reason it may not. */
    static String deniedPaths(List<Path> paths,Path root,java.util.function.Predicate<AgentUiPermission> permitted){
        if(!permitted.test(AgentUiPermission.FILES))return "The agent may not create, rename or delete files in this session";
        if(root==null)return "No project is open";
        Path project=root.toAbsolutePath().normalize();var policy=AgentWorkbenchUi.projectPolicy();
        for(Path candidate:paths){
            Path path=candidate.toAbsolutePath().normalize();
            if(path.equals(project))return "The project folder itself cannot be changed";
            if(!path.startsWith(project))return "That path is outside the project";
            try{policy.checkPath(project.relativize(path),AgentPolicy.Capability.APPLY);}catch(WorkspaceApiException blocked){return "That file is protected: "+project.relativize(path);}
        }
        return null;
    }
}
