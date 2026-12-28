/*
 * DuoGlide 上屏鼠标守护进程（arm64）。
 *
 * 通过 /dev/uinput 创建一个标准外接鼠标设备（EV_REL / EV_KEY），由 Android
 * InputReader 的光标映射器接管：系统原生显示鼠标指针，hover / 左右键 / 滚轮
 * 与真实 USB / 蓝牙鼠标一致，工作在上屏（默认显示屏）。
 *
 * 从 stdin 逐行读取指令（参数均为代码生成的数字，不拼接用户输入）：
 *   M <dx> <dy>   相对移动（像素）
 *   C <0|1>       左键 / 右键点击
 *   S <ticks>     垂直滚轮（整数刻度，正负由上层决定）
 *   Q             退出并销毁虚拟设备
 */
#include <linux/uinput.h>
#include <linux/input.h>
#include <sys/ioctl.h>
#include <sys/time.h>
#include <fcntl.h>
#include <unistd.h>
#include <string.h>
#include <stdio.h>
#include <stdlib.h>

static int g_fd = -1;

static void emit(int type, int code, int val) {
    struct input_event ie;
    memset(&ie, 0, sizeof(ie));
    gettimeofday(&ie.time, NULL);
    ie.type = (unsigned short) type;
    ie.code = (unsigned short) code;
    ie.value = val;
    if (g_fd >= 0) {
        ssize_t ignored = write(g_fd, &ie, sizeof(ie));
        (void) ignored;
    }
}

static void syn(void) {
    emit(EV_SYN, SYN_REPORT, 0);
}

static int create_mouse(void) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) return -1;
    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_KEYBIT, BTN_LEFT);
    ioctl(fd, UI_SET_KEYBIT, BTN_RIGHT);
    ioctl(fd, UI_SET_KEYBIT, BTN_MIDDLE);
    ioctl(fd, UI_SET_EVBIT, EV_REL);
    ioctl(fd, UI_SET_RELBIT, REL_X);
    ioctl(fd, UI_SET_RELBIT, REL_Y);
    ioctl(fd, UI_SET_RELBIT, REL_WHEEL);
    ioctl(fd, UI_SET_RELBIT, REL_HWHEEL);

    struct uinput_setup usetup;
    memset(&usetup, 0, sizeof(usetup));
    usetup.id.bustype = BUS_USB;
    usetup.id.vendor = 0x1209;
    usetup.id.product = 0x0001;
    usetup.id.version = 1;
    strncpy(usetup.name, "DuoGlide Virtual Mouse", UINPUT_MAX_NAME_SIZE - 1);
    if (ioctl(fd, UI_DEV_SETUP, &usetup) != 0) {
        close(fd);
        return -1;
    }
    if (ioctl(fd, UI_DEV_CREATE) != 0) {
        close(fd);
        return -1;
    }
    return fd;
}

static void click_button(int button) {
    int code = (button == 1) ? BTN_RIGHT : (button == 2 ? BTN_MIDDLE : BTN_LEFT);
    emit(EV_KEY, code, 1);
    syn();
    usleep(28000);
    emit(EV_KEY, code, 0);
    syn();
}

int main(void) {
    g_fd = create_mouse();
    if (g_fd < 0) {
        printf("ERR\n");
        fflush(stdout);
        return 1;
    }
    // 等 InputReader 完成热插拔识别，再宣告就绪
    usleep(120000);
    printf("READY\n");
    fflush(stdout);

    char line[256];
    double accX = 0.0, accY = 0.0;
    double wheelAcc = 0.0;
    while (fgets(line, sizeof(line), stdin) != NULL) {
        if (line[0] == 'Q') break;
        if (line[0] == 'M') {
            double dx = 0.0, dy = 0.0;
            if (sscanf(line + 1, "%lf %lf", &dx, &dy) == 2) {
                accX += dx;
                accY += dy;
                int ix = (int) accX;
                int iy = (int) accY;
                if (ix != 0 || iy != 0) {
                    accX -= ix;
                    accY -= iy;
                    if (ix != 0) emit(EV_REL, REL_X, ix);
                    if (iy != 0) emit(EV_REL, REL_Y, iy);
                    syn();
                }
            }
        } else if (line[0] == 'C') {
            int button = atoi(line + 1);
            click_button(button);
        } else if (line[0] == 'S') {
            double dy = 0.0;
            if (sscanf(line + 1, "%lf", &dy) == 1) {
                wheelAcc += dy;
                int ticks = (int) wheelAcc;
                if (ticks != 0) {
                    wheelAcc -= ticks;
                    emit(EV_REL, REL_WHEEL, ticks);
                    syn();
                }
            }
        }
    }

    ioctl(g_fd, UI_DEV_DESTROY);
    close(g_fd);
    g_fd = -1;
    return 0;
}
