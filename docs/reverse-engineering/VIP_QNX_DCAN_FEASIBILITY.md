# QNX direct DCAN access: feasibility assessment

Related: issue #61. 2026-11-30.

TI DRA7 Linux platform descriptions and DCAN driver documentation establish that MPU-side DCAN support exists on the reference platform. QNX also publishes a Jacinto 6 DRA74x BSP. These facts do not establish that the specific Delphi production unit permits AP-side access, nor that its BSP contains a DCAN driver. The exact board topology, access permissions and ownership remain unverified. The VIP input SHA-256 was rechecked: e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716. EXTBIN_APPS.bin was identified as gzip-compressed, but its contents were not analyzed in this assessment.

Prior phases document VIP initialization of both DCAN controllers and all 64 message objects per controller. Independent simultaneous drivers could contend for shared message-interface registers, interrupts, clocks and receive state. Some reads may have hardware side effects; memory visibility is not equivalent to passive capture. No direct MMIO access, controller reconfiguration, firmware modifications or hardware tests were performed.

Recommended investigation: static inventory of the actual QNX BSP, startup configuration and existing HiSIP/CAN services. For independent passive raw-frame capture use an isolated bench and a dedicated external listen-only CAN interface; for infotainment status prefer existing HiSIP consumers. A separate driver is only a candidate for an isolated setup with verified exclusive ownership and no interference with production vehicle controls.

References:
- https://git.ti.com/cgit/ti-linux-kernel/ti-linux-kernel-next/tree/arch/arm/boot/dts/dra7-l4.dtsi?id=cc2a2c720c52761a223dfa15df65a2eda184398e
- https://software-dl.ti.com/processor-sdk-linux/esd/docs/04_03_00_05/linux/Foundational_Components.html
- https://community.qnx.com/sf/wiki/do/viewPage/projects.bsp/wiki/TexasInstrumentsJacinto6DRA74xEVM
