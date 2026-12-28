#!/usr/bin/env bash
#
# 使用 jpackage 为 file-hub 生成 Linux 应用镜像或安装包。
# 必须在 Linux 上运行，使用 JDK 21+（jpackage 随 JDK 提供）。
# 参数采用与 Windows/macOS 脚本一致的 --xxx 形式，不读取 APP_JAR/SKIP_BUILD 等自定义环境变量。
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

AppName="file-hub"
AppVersion=""
AppVersionExplicit=0
Modules="java.se,jdk.unsupported,jdk.crypto.ec"
Type="app-image"
JavaHomeArg=""
JarArg=""
MvnArg=""
IconArg=""
DebMaintainer="file-hub <maintainer@example.com>"
RpmLicenseType="Proprietary"
SkipBuild=0
ShowHelp=0

usage() {
    cat <<'EOF'
用法: ./packaging/package-linux.sh [选项]

选项:
  --java-home <dir>          JDK 21+ 目录；不传时使用 PATH 中的 java/jpackage，不读取 JAVA_HOME
  --jar <path>               预先构建好的可执行 jar；指定后自动跳过 Maven 编译
  --type <type>              app-image（默认）、deb、rpm
  --skip-build               跳过 Maven，使用 target/file-hub-*.jar
  --app-version <ver>        应用版本，默认读取项目 pom.xml 的 version
  --name <name>              应用名称，默认 file-hub
  --modules <list>           jlink 模块列表，默认 java.se,jdk.unsupported,jdk.crypto.ec
  --icon <path>              可选，Linux 图标（.png）
  --mvn <path>               可选，Maven 可执行文件
  --deb-maintainer <string>  deb 维护者，默认 file-hub <maintainer@example.com>
  --rpm-license-type <type>  rpm license 类型，默认 Proprietary
  --help, -h                 显示帮助

示例:
  ./packaging/package-linux.sh --java-home /opt/jdk-21 --jar /opt/artifacts/file-hub-0.1.2.jar
  ./packaging/package-linux.sh --java-home /opt/jdk-21 --type deb --skip-build
EOF
}

die() {
    echo "错误: $*" >&2
    exit 1
}

need_value() {
    if [[ $# -lt 2 || -z "${2:-}" ]]; then
        die "参数 $1 缺少参数值"
    fi
}

parse_args() {
    while [[ $# -gt 0 ]]; do
        case "$1" in
            --java-home)
                need_value "$@"
                JavaHomeArg="$2"
                shift 2
                ;;
            --java-home=*)
                JavaHomeArg="${1#*=}"
                [[ -n "$JavaHomeArg" ]] || die "参数 --java-home 缺少参数值"
                shift
                ;;
            --jar)
                need_value "$@"
                JarArg="$2"
                shift 2
                ;;
            --jar=*)
                JarArg="${1#*=}"
                [[ -n "$JarArg" ]] || die "参数 --jar 缺少参数值"
                shift
                ;;
            --type)
                need_value "$@"
                Type="$2"
                shift 2
                ;;
            --type=*)
                Type="${1#*=}"
                shift
                ;;
            --app-version)
                need_value "$@"
                AppVersion="$2"
                AppVersionExplicit=1
                shift 2
                ;;
            --app-version=*)
                AppVersion="${1#*=}"
                AppVersionExplicit=1
                shift
                ;;
            --name)
                need_value "$@"
                AppName="$2"
                shift 2
                ;;
            --name=*)
                AppName="${1#*=}"
                shift
                ;;
            --modules)
                need_value "$@"
                Modules="$2"
                shift 2
                ;;
            --modules=*)
                Modules="${1#*=}"
                shift
                ;;
            --icon)
                need_value "$@"
                IconArg="$2"
                shift 2
                ;;
            --icon=*)
                IconArg="${1#*=}"
                shift
                ;;
            --mvn)
                need_value "$@"
                MvnArg="$2"
                shift 2
                ;;
            --mvn=*)
                MvnArg="${1#*=}"
                shift
                ;;
            --deb-maintainer)
                need_value "$@"
                DebMaintainer="$2"
                shift 2
                ;;
            --deb-maintainer=*)
                DebMaintainer="${1#*=}"
                shift
                ;;
            --rpm-license-type)
                need_value "$@"
                RpmLicenseType="$2"
                shift 2
                ;;
            --rpm-license-type=*)
                RpmLicenseType="${1#*=}"
                shift
                ;;
            --skip-build)
                SkipBuild=1
                shift
                ;;
            --help|-h)
                ShowHelp=1
                shift
                ;;
            *)
                die "未知参数: $1（使用 --help 查看用法）"
                ;;
        esac
    done
}

parse_args "$@"

if [[ "$ShowHelp" == "1" ]]; then
    usage
    exit 0
fi

if [[ "$AppVersionExplicit" != "1" ]]; then
    AppVersion="$(awk '
        /<artifactId>file-hub<\/artifactId>/ { found=1; next }
        found && /<version>[^<]+<\/version>/ {
            line=$0
            sub(/^.*<version>/, "", line)
            sub(/<\/version>.*$/, "", line)
            print line
            exit
        }
    ' "$PROJECT_DIR/pom.xml" 2>/dev/null || true)"
    [[ -n "$AppVersion" ]] || die "无法从 pom.xml 读取服务端版本，请通过 --app-version 指定"
fi
case "$Type" in
    app-image|deb|rpm) ;;
    *) die "--type 仅支持 app-image、deb、rpm，当前值: $Type" ;;
esac
[[ -n "$AppName" ]] || die "--name 不能为空"
[[ -n "$AppVersion" ]] || die "--app-version 不能为空"
[[ -n "$Modules" ]] || die "--modules 不能为空"

if [[ -n "$JavaHomeArg" ]]; then
    [[ -d "$JavaHomeArg" ]] || die "JDK 目录不存在: $JavaHomeArg"
    JAVA="$JavaHomeArg/bin/java"
    JPACKAGE="$JavaHomeArg/bin/jpackage"
    [[ -x "$JAVA" && -x "$JPACKAGE" ]] || die "未在 JDK 目录找到 java 或 jpackage: $JavaHomeArg"
    # 仅影响本脚本启动的子进程，确保 Maven/jpackage 使用指定的 JDK
    export JAVA_HOME="$JavaHomeArg"
else
    JAVA="java"
    JPACKAGE="jpackage"
fi

if [[ ! -x "$JPACKAGE" ]] && ! command -v "$JPACKAGE" >/dev/null 2>&1; then
    die "未找到 jpackage，请通过 --java-home 指定 JDK 21+ 目录"
fi
if [[ ! -x "$JAVA" ]] && ! command -v "$JAVA" >/dev/null 2>&1; then
    die "未找到 java，请通过 --java-home 指定 JDK 21+ 目录"
fi

JAVA_VERSION_LINE="$("$JAVA" -version 2>&1 | head -n 1)"
JAVA_VERSION="$("$JAVA" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')"
JAVA_MAJOR="${JAVA_VERSION%%.*}"
if [[ "$JAVA_MAJOR" == "1" ]]; then
    JAVA_MAJOR="$(echo "$JAVA_VERSION" | cut -d. -f2)"
fi
if [[ -z "$JAVA_MAJOR" || "$JAVA_MAJOR" -lt 21 ]]; then
    die "需要 JDK 21+ 才能启用虚拟线程并打包，当前: $JAVA_VERSION_LINE。可通过 --java-home 指定 JDK 目录"
fi

run_mvn() {
    if [[ -n "$MvnArg" ]]; then
        [[ -f "$MvnArg" || -x "$MvnArg" ]] || die "指定的 Maven 不存在: $MvnArg"
        "$MvnArg" "$@"
    elif command -v mvn >/dev/null 2>&1; then
        mvn "$@"
    elif [[ -x "$PROJECT_DIR/mvnw" ]]; then
        "$PROJECT_DIR/mvnw" "$@"
    elif [[ -f "$PROJECT_DIR/mvnw" ]]; then
        sh "$PROJECT_DIR/mvnw" "$@"
    else
        die "未找到 Maven，请安装 mvn、通过 --mvn 指定，或直接通过 --jar 指定预构建 jar"
    fi
}

JAR_PATH=""
if [[ -n "$JarArg" ]]; then
    [[ -f "$JarArg" ]] || die "指定的 jar 不存在: $JarArg"
    JAR_PATH="$JarArg"
    SkipBuild=1
fi

if [[ "$SkipBuild" != "1" ]]; then
    echo "使用 Maven 打包..."
    (cd "$PROJECT_DIR" && run_mvn -B -DskipTests package)
fi

if [[ -z "$JAR_PATH" && -d "$PROJECT_DIR/target" ]]; then
    JAR_PATH="$(find "$PROJECT_DIR/target" -maxdepth 1 -type f -name 'file-hub-*.jar' ! -name '*.original' | sort | tail -n 1)"
fi
[[ -n "$JAR_PATH" ]] || die "未找到 $PROJECT_DIR/target/file-hub-*.jar，请先执行 Maven package，或通过 --jar 指定 jar 路径"

JAR_NAME="$(basename "$JAR_PATH")"
OUT_ROOT="$PROJECT_DIR/build/jpackage"
STAGE_DIR="$OUT_ROOT/stage"
DIST_DIR="$OUT_ROOT/dist"
rm -rf "$OUT_ROOT"
mkdir -p "$STAGE_DIR" "$DIST_DIR"
cp "$JAR_PATH" "$STAGE_DIR/$JAR_NAME"

JPACKAGE_ARGS=(
    --type "$Type"
    --name "$AppName"
    --app-version "$AppVersion"
    --input "$STAGE_DIR"
    --main-jar "$JAR_NAME"
    --dest "$DIST_DIR"
    --description "FileHub file management service"
    --vendor "kingshine"
    --add-modules "$Modules"
    --java-options "-Dfile.encoding=UTF-8"
)

if [[ -n "$IconArg" ]]; then
    [[ -f "$IconArg" ]] || die "指定的图标不存在: $IconArg"
    JPACKAGE_ARGS+=(--icon "$IconArg")
fi

if [[ "$Type" == "deb" ]]; then
    JPACKAGE_ARGS+=(--linux-deb-maintainer "$DebMaintainer")
elif [[ "$Type" == "rpm" ]]; then
    JPACKAGE_ARGS+=(--linux-rpm-license-type "$RpmLicenseType")
fi

echo "开始 jpackage（$Type）..."
"$JPACKAGE" "${JPACKAGE_ARGS[@]}"

echo "打包完成，输出目录: $DIST_DIR"
ls -la "$DIST_DIR"