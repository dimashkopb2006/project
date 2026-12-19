#!/bin/bash
cd "$(dirname "$0")" || exit 1

if ! java_home=$(/usr/libexec/java_home -v 25 2>/dev/null); then
    printf '%s\n' 'Для FreelanceKZ требуется установленный JDK 25.' >&2
    exit 1
fi

jar=FreelanceKZ.jar
if [[ -f target/FreelanceKZ.jar && ( ! -f "$jar" || target/FreelanceKZ.jar -nt "$jar" ) ]]; then
    jar=target/FreelanceKZ.jar
fi
if [[ ! -f "$jar" ]]; then
    printf '%s\n' 'FreelanceKZ.jar не найден. Соберите проект командой mvn clean package.' >&2
    exit 1
fi

if [[ ${1:-} == --setup-admin ]]; then
    shift
    email_pattern='^[^[:space:]@]+@[^[:space:]@]+\.[^[:space:]@]+$'
    while true; do
        read -r -p 'Почта администратора: ' FREELANCEKZ_ADMIN_EMAIL || exit 1
        if [[ $FREELANCEKZ_ADMIN_EMAIL =~ $email_pattern && ${#FREELANCEKZ_ADMIN_EMAIL} -le 255 ]]; then
            break
        fi
        printf '%s\n' 'Введи полный адрес почты, например name@example.com.' >&2
    done

    while true; do
        IFS= read -r -p 'Пароль администратора (минимум 12 символов): ' FREELANCEKZ_ADMIN_PASSWORD || exit 1
        if (( ${#FREELANCEKZ_ADMIN_PASSWORD} < 12 )); then
            printf '%s\n' 'Пароль слишком короткий. Введи минимум 12 символов.' >&2
            continue
        fi
        password_bytes=$(LC_ALL=C; printf '%s' "${#FREELANCEKZ_ADMIN_PASSWORD}")
        if (( password_bytes > 72 )); then
            printf '%s\n' 'Пароль длиннее 72 байт. Выбери более короткую фразу.' >&2
            continue
        fi
        break
    done
    export FREELANCEKZ_ADMIN_EMAIL FREELANCEKZ_ADMIN_PASSWORD
fi

exec "$java_home/bin/java" -jar "$jar" "$@"
