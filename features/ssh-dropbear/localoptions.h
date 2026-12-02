/* MIB2 Delphi (QNX 6.5.0 armle-v7) SD build. Overrides default_options.h. */
#define DROPBEAR_MIB2_PASSFILE 1

/* Everything lives on the SD card; paths are given on the command line. */
#define DSS_PRIV_FILENAME "/sdc1/ssh/dropbear_dss_host_key"
#define RSA_PRIV_FILENAME "/sdc1/ssh/dropbear_rsa_host_key"
#define ECDSA_PRIV_FILENAME "/sdc1/ssh/dropbear_ecdsa_host_key"
#define ED25519_PRIV_FILENAME "/sdc1/ssh/dropbear_ed25519_host_key"
#define DROPBEAR_PIDFILE "/tmp/dropbear.pid"

/* Shell environment after login. MIB2 tools live in /extbin/apps. */
#define DEFAULT_PATH "/usr/bin:/bin:/proc/boot:/sbin:/usr/sbin:/extbin/apps/bin:/extbin/apps/usr/bin"
#define DEFAULT_ROOT_PATH "/sdc1/ssh:/sdc2/ssh:/usr/sbin:/usr/bin:/sbin:/bin:/proc/boot:/extbin/apps/bin:/extbin/apps/usr/bin"
#define SFTPSERVER_PATH "/sdc1/ssh/sftp-server"

/* Features */
#define DROPBEAR_X11FWD 0
#define DROPBEAR_SVR_AGENTFWD 0
#define DROPBEAR_CLI_AGENTFWD 0
#define DROPBEAR_SVR_REMOTETCPFWD 0
#define DROPBEAR_SVR_LOCALTCPFWD 1
#define DROPBEAR_SVR_PASSWORD_AUTH 1
#define DROPBEAR_SVR_PUBKEY_AUTH 1
#define DROPBEAR_SFTPSERVER 0
#define DROPBEAR_DSS 0
#define DROPBEAR_RSA 1
#define DROPBEAR_ECDSA 1
#define DROPBEAR_ED25519 1
#define DROPBEAR_USER_ALGO_LIST 0
#define DO_MOTD 0
#define DROPBEAR_DELAY_HOSTKEY 0
