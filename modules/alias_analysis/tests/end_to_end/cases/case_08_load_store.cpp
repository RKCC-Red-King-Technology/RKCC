int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = p;
    int *r = &b;

    *p = 50;

    int c = *q + *r;

    return 0;
}
