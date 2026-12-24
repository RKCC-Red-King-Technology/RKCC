int main() {
    int a = 10;
    int b = 20;
    int *p = &a;
    int *q = p;
    p = &b;
    return 0;
}
