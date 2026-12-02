extern int *__get_errno_ptr(void);
#define errno (*__get_errno_ptr())
