// Minimal C++ probe for the QNX 6.5.0 cpp-ne (Dinkum, no exceptions) ABI.
// Never executed on the host; built only to inspect ELF/ABI properties.
#include <string>
#include <vector>
#include <map>
#include <cstdio>

struct Base {
    virtual ~Base() {}
    virtual int value() const = 0;
};

struct Derived : Base {
    explicit Derived(int v) : v_(v) {}
    virtual int value() const { return v_; }
    int v_;
};

int main()
{
    std::vector<Base *> items;
    std::map<std::string, int> names;
    for (int i = 0; i < 4; ++i) {
        items.push_back(new Derived(i));
        names[std::string("item")] += i;
    }
    int sum = 0;
    for (std::vector<Base *>::size_type i = 0; i < items.size(); ++i) {
        sum += items[i]->value();
        delete items[i];
    }
    std::printf("sum=%d map=%d\n", sum, names["item"]);
    return 0;
}
