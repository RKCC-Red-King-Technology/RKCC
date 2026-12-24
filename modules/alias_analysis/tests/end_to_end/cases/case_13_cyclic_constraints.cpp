int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = &b;

    p = q;
    q = p;

    return 0;
}
