int main() {
    int a = 10;
    int *p = &a;
    int *q = &a;

    {
        int b = 20;
        p = &b;
    }

    return 0;
}
