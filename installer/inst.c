#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

static char *replace(char *s, const char *a, const char *b) {
    char *p = strstr(s, a);
    if (!p) return s;
    char *out = malloc(strlen(s) + strlen(b) + 1);
    sprintf(out, "%.*s%s%s", (int)(p - s), s, b, p + strlen(a));
    return out;
}

static void drop(char *s, const char *line) {
    char *p;
    while ((p = strstr(s, line))) {
        char *end = p + strlen(line);
        if (*end == '\r') end++;
        if (*end == '\n') end++;
        memmove(p, end, strlen(end) + 1);
    }
}

static const wchar_t *path(const wchar_t *dir, const wchar_t *name) {
    static wchar_t buf[4][MAX_PATH * 2];
    static int i;
    i = (i + 1) % 4;
    _snwprintf(buf[i], MAX_PATH * 2 - 1, L"%ls\\%ls", dir, name);
    return buf[i];
}

static const char *install(int argc, wchar_t **argv) {
    wchar_t root[MAX_PATH], app[MAX_PATH * 2];
    if (argc > 1) wcsncpy(root, argv[1], MAX_PATH - 1), root[MAX_PATH - 1] = 0;
        else {
        const wchar_t *local = _wgetenv(L"LOCALAPPDATA");
        if (!local) return "No encontre LOCALAPPDATA";
        _snwprintf(root, MAX_PATH - 1, L"%ls\\Kawaii Animes", local);
        root[MAX_PATH - 1] = 0;
    }
    wcscpy(app, path(root, L"app"));
    const wchar_t *cfg = path(app, L"Kawaii Animes.cfg");

    static char text[65536];
    FILE *f = _wfopen(cfg, L"rb");
    if (!f) return "No encontre app\\Kawaii Animes.cfg";
    size_t n = fread(text, 1, sizeof text - 1, f);
    fclose(f);
    text[n] = 0;

    char *out = text;
    const char *original = "app.mainclass=com.darkdeveloper.kawaiianimes.MainKt";
    int first = strstr(text, original) != NULL;
    out = replace(out, original, "app.mainclass=Launcher");
    out = replace(out, "app.mainclass=Arrancador", "app.mainclass=Launcher");
    drop(out, "app.classpath=$APPDIR\\presence.jar");
    drop(out, "app.classpath=$APPDIR\\presencia.jar");
    char *at = strstr(out, "app.classpath=");
    if (!at) at = strstr(out, "app.mainclass=");
    if (at) {
        const char *line = strstr(text, "\r\n")
            ? "app.classpath=$APPDIR\\presence.jar\r\n"
            : "app.classpath=$APPDIR\\presence.jar\n";
        char *merged = malloc(strlen(out) + strlen(line) + 1);
        sprintf(merged, "%.*s%s%s", (int)(at - out), out, line, at);
        out = merged;
    }
    if (!strstr(out, "app.mainclass=Launcher")) return "No reconozco el archivo de configuracion";

    HRSRC r = FindResourceW(NULL, MAKEINTRESOURCEW(1), (LPCWSTR)RT_RCDATA);
    DWORD size = SizeofResource(NULL, r);
    const void *jar = LockResource(LoadResource(NULL, r));
    f = _wfopen(path(app, L"presence.jar"), L"wb");
    if (!f) return "No pude escribir presence.jar";
    int ok = fwrite(jar, 1, size, f) == size;
    if (fclose(f) || !ok) return "No pude escribir presence.jar";

    if (first) CopyFileW(cfg, path(app, L"Kawaii Animes.cfg.bak"), FALSE);
    f = _wfopen(cfg, L"wb");
    if (!f) return "No pude escribir la configuracion";
    fputs(out, f);
    fclose(f);

    DeleteFileW(path(app, L"presence.dll"));
    DeleteFileW(path(app, L"presencia.dll"));
    DeleteFileW(path(app, L"presencia.jar"));

    const wchar_t *data = _wgetenv(L"APPDATA");
    if (data) {
        const wchar_t *dir = path(data, L"KawaiiAnimes");
        CreateDirectoryW(dir, NULL);
        CopyFileW(path(app, L"presencia\\historial.db"), path(dir, L"historial.db"), TRUE);
    }
    return NULL;
}

int wmain(int argc, wchar_t **argv) {
    const char *error = install(argc, argv);
    if (error) printf("Error: %s. Cierre la app y vuelva a intentarlo\n", error);
    else puts("Listo, ya puede abrir Kawaii Animes.");
    puts("Presione Enter para salir");
    getchar();
    return error != NULL;
}
