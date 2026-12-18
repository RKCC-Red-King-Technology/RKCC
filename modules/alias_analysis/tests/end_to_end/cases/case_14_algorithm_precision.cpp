int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = &b;
    int *r = p;

    r = q;

    return 0;
}
