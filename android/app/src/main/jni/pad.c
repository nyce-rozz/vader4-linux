// Acesso direto ao controle pelo Linux do celular. Só funciona no processo do Shizuku, que roda como "shell".
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <poll.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <unistd.h>

#define VENDOR 0xD7D7
#define PRODUCT 0x0041
#define MAX_NODES 4
#define MAX_EVENTS 64

typedef struct {
    int in[MAX_NODES];
    int count;
    int out;
} Pad;

// Só existe um. Fica aqui, e não em um número no Java, porque em ARM64 um ponteiro pode parecer negativo.
static Pad *current;

enum { STAGE_LIST = 1, STAGE_GRAB = 2, STAGE_CREATE = 3 };

static jint failure(int stage, int error) { return -(stage << 16 | error); }

static int has(const unsigned long *bits, int code) {
    int size = 8 * sizeof(long);
    return bits[code / size] >> (code % size) & 1;
}

static int any_key_down(int fd) {
    unsigned long keys[KEY_CNT / (8 * sizeof(long)) + 1] = {0};
    if (ioctl(fd, EVIOCGKEY(sizeof keys), keys) < 0) return 0;
    for (int i = 0; i < KEY_CNT; i++) if (has(keys, i)) return 1;
    return 0;
}

static void close_pad(Pad *p) {
    if (p->out >= 0) {
        ioctl(p->out, UI_DEV_DESTROY);
        close(p->out);
    }
    for (int i = 0; i < p->count; i++) close(p->in[i]);  // fechar também devolve o controle ao Android
    free(p);
}

static int put_all(int fd, const void *data, size_t size) {
    return write(fd, data, size) == (ssize_t) size ? 0 : -1;
}

// O formato antigo do uinput: funciona também nos kernels 3.18 e 4.4 dos Androids 8 e 9.
static int create_xbox(void) {
    static const int keys[] = {BTN_A, BTN_B, BTN_X, BTN_Y, BTN_TL, BTN_TR, BTN_SELECT, BTN_START, BTN_MODE, BTN_THUMBL, BTN_THUMBR};
    static const int sticks[] = {ABS_X, ABS_Y, ABS_RX, ABS_RY};
    static const int triggers[] = {ABS_Z, ABS_RZ};
    static const int hats[] = {ABS_HAT0X, ABS_HAT0Y};
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -1;

    struct uinput_user_dev dev = {.id = {.bustype = BUS_USB, .vendor = 0x045E, .product = 0x028E, .version = 0x0114}};
    strcpy(dev.name, "Microsoft X-Box 360 pad");
    int bad = ioctl(fd, UI_SET_EVBIT, EV_KEY) | ioctl(fd, UI_SET_EVBIT, EV_ABS);
    for (size_t i = 0; i < sizeof keys / sizeof *keys; i++) bad |= ioctl(fd, UI_SET_KEYBIT, keys[i]);
    for (int i = 0; i < 4; i++) {
        bad |= ioctl(fd, UI_SET_ABSBIT, sticks[i]);
        dev.absmin[sticks[i]] = -32768;
        dev.absmax[sticks[i]] = 32767;
        dev.absfuzz[sticks[i]] = 16;
        dev.absflat[sticks[i]] = 3840;  // a mesma folga que o controle declara: 15 em 128
    }
    for (int i = 0; i < 2; i++) {
        bad |= ioctl(fd, UI_SET_ABSBIT, triggers[i]) | ioctl(fd, UI_SET_ABSBIT, hats[i]);
        dev.absmax[triggers[i]] = 255;
        dev.absmin[hats[i]] = -1;
        dev.absmax[hats[i]] = 1;
    }
    if (bad || put_all(fd, &dev, sizeof dev) || ioctl(fd, UI_DEV_CREATE)) {
        int e = errno;
        close(fd);
        errno = e;
        return -1;
    }
    return fd;
}

// 1: aberto. 0: o controle não está aqui. < 0: a etapa e o erro.
JNIEXPORT jint JNICALL Java_io_github_nycerozz_vader4_NativePad_open(JNIEnv *env, jclass type) {
    static int waits = 0;
    DIR *dir = opendir("/dev/input");
    if (!dir) return failure(STAGE_LIST, errno);
    Pad *p = calloc(1, sizeof *p);
    p->out = -1;
    int opened = 0, denied = 0, busy = 0;
    struct dirent *e;
    while ((e = readdir(dir)) && p->count < MAX_NODES) {
        if (strncmp(e->d_name, "event", 5)) continue;
        char path[300];
        snprintf(path, sizeof path, "/dev/input/%s", e->d_name);
        int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0) {
            if (errno == EACCES || errno == EPERM) denied = errno;
            continue;
        }
        opened++;
        struct input_id id;
        if (ioctl(fd, EVIOCGID, &id) == 0 && id.vendor == VENDOR && id.product == PRODUCT) {
            p->in[p->count++] = fd;
            busy |= any_key_down(fd);
        } else {
            close(fd);
        }
    }
    closedir(dir);

    jint result = 0;
    if (p->count == 0) {
        if (!opened && denied) result = failure(STAGE_LIST, denied);
        close_pad(p);
        return result;
    }
    // Pegar o controle com um botão apertado deixaria esse botão preso para o Android. Espera soltar, mas não para sempre.
    if (busy && waits++ < 5) {
        close_pad(p);
        return 0;
    }
    waits = 0;
    for (int i = 0; i < p->count; i++) {
        if (ioctl(p->in[i], EVIOCGRAB, 1)) {
            result = failure(STAGE_GRAB, errno);
            close_pad(p);
            return result;
        }
    }
    p->out = create_xbox();
    if (p->out < 0) {
        result = failure(STAGE_CREATE, errno);
        close_pad(p);
        return result;
    }
    current = p;
    return 1;
}

// Depois de uma fila cheia (SYN_DROPPED), o que vale é o estado atual, não os eventos que sobraram.
static int snapshot(int fd, jint *out, int room) {
    unsigned long keys[KEY_CNT / (8 * sizeof(long)) + 1] = {0};
    static const int codes[] = {304, 305, 307, 308, 310, 311, 312, 313, 314, 315, 317, 318, 256, 28, 161, 402, 403, 377, 398};
    static const int axes[] = {ABS_X, ABS_Y, ABS_Z, ABS_RZ, ABS_GAS, ABS_BRAKE, ABS_HAT0X, ABS_HAT0Y};
    int n = 0;
    ioctl(fd, EVIOCGKEY(sizeof keys), keys);
    for (size_t i = 0; i < sizeof codes / sizeof *codes && n + 3 <= room; i++) {
        out[n++] = EV_KEY; out[n++] = codes[i]; out[n++] = has(keys, codes[i]);
    }
    for (size_t i = 0; i < sizeof axes / sizeof *axes && n + 3 <= room; i++) {
        struct input_absinfo a;
        if (ioctl(fd, EVIOCGABS(axes[i]), &a)) continue;
        out[n++] = EV_ABS; out[n++] = axes[i]; out[n++] = a.value;
    }
    if (n + 3 <= room) { out[n++] = EV_SYN; out[n++] = SYN_REPORT; out[n++] = 0; }
    return n;
}

// Quantos números foram escritos em [buffer], ou -1 se o controle sumiu.
JNIEXPORT jint JNICALL Java_io_github_nycerozz_vader4_NativePad_read(JNIEnv *env, jclass type, jint timeout, jintArray buffer) {
    Pad *p = current;
    struct pollfd fds[MAX_NODES];
    for (int i = 0; i < p->count; i++) fds[i] = (struct pollfd) {.fd = p->in[i], .events = POLLIN};
    int ready = poll(fds, p->count, timeout);
    if (ready < 0) return errno == EINTR ? 0 : -1;

    int size = (*env)->GetArrayLength(env, buffer), n = 0;
    jint out[MAX_EVENTS * 3 * MAX_NODES + 128];
    if (size > (int) (sizeof out / sizeof *out)) size = sizeof out / sizeof *out;
    for (int i = 0; i < p->count; i++) {
        if (!fds[i].revents) continue;
        struct input_event ev[MAX_EVENTS];
        ssize_t got = read(p->in[i], ev, sizeof ev);
        if (got < 0) {
            if (errno == EAGAIN || errno == EINTR) continue;
            return -1;
        }
        for (size_t j = 0; j < got / sizeof *ev && n + 3 <= size; j++) {
            if (ev[j].type == EV_SYN && ev[j].code == SYN_DROPPED) {
                while (read(p->in[i], ev, sizeof ev) > 0) {}
                n += snapshot(p->in[i], out + n, size - n);
                break;
            }
            out[n++] = ev[j].type; out[n++] = ev[j].code; out[n++] = ev[j].value;
        }
    }
    (*env)->SetIntArrayRegion(env, buffer, 0, n, out);
    return n;
}

JNIEXPORT jboolean JNICALL Java_io_github_nycerozz_vader4_NativePad_write(JNIEnv *env, jclass type, jintArray events) {
    Pad *p = current;
    jint in[MAX_EVENTS * 3];
    struct input_event ev[MAX_EVENTS];
    int count = (*env)->GetArrayLength(env, events) / 3;
    if (count > MAX_EVENTS) return JNI_FALSE;
    (*env)->GetIntArrayRegion(env, events, 0, count * 3, in);
    memset(ev, 0, sizeof ev);
    for (int i = 0; i < count; i++) {
        ev[i].type = in[i * 3];
        ev[i].code = in[i * 3 + 1];
        ev[i].value = in[i * 3 + 2];
    }
    return put_all(p->out, ev, count * sizeof *ev) == 0;
}

JNIEXPORT void JNICALL Java_io_github_nycerozz_vader4_NativePad_close(JNIEnv *env, jclass type) {
    if (current) close_pad(current);
    current = NULL;
}
