Set WshShell = CreateObject("WScript.Shell")
Set FSO = CreateObject("Scripting.FileSystemObject")
strPath = FSO.GetParentFolderName(WScript.ScriptFullName)
WshShell.CurrentDirectory = strPath

Function GetPythonExe()
    Dim localApp, cand
    localApp = WshShell.ExpandEnvironmentStrings("%LOCALAPPDATA%")
    cand = localApp & "\Programs\Python\Python312\python.exe"
    If FSO.FileExists(cand) Then
        GetPythonExe = """" & cand & """"
        Exit Function
    End If
    cand = localApp & "\Programs\Python\Python311\python.exe"
    If FSO.FileExists(cand) Then
        GetPythonExe = """" & cand & """"
        Exit Function
    End If
    cand = localApp & "\Programs\Python\Python310\python.exe"
    If FSO.FileExists(cand) Then
        GetPythonExe = """" & cand & """"
        Exit Function
    End If
    GetPythonExe = "python"
End Function

pyExe = GetPythonExe()

' Check if port 8000 is already active
Set objExec = WshShell.Exec("cmd.exe /c netstat -ano | findstr :8000")
strOut = objExec.StdOut.ReadAll()

If InStr(strOut, "LISTENING") = 0 Then
    ' 0 = Hide window completely (run silently in background with log redirection)
    WshShell.Run "cmd.exe /c " & pyExe & " -m uvicorn main:app --host 0.0.0.0 --port 8000 > """ & strPath & "\backend.log"" 2>&1", 0, False
End If

' Start Cloudflare Public HTTPS Tunnel in background
Set objExec2 = WshShell.Exec("cmd.exe /c tasklist | findstr /i cloudflared.exe")
strOut2 = objExec2.StdOut.ReadAll()
If InStr(strOut2, "cloudflared.exe") = 0 Then
    WshShell.Run "cmd.exe /c " & pyExe & " tunnel_runner.py > """ & strPath & "\tunnel.log"" 2>&1", 0, False
End If
