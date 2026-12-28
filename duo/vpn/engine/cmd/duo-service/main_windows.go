// duo-service is DUO's privileged helper. See internal/service.
package main

import (
	"fmt"
	"os"

	"duo/engine/internal/service"
)

// version is set by the build script.
var version = "dev"

func main() {
	var err error
	switch args := os.Args[1:]; {
	case len(args) == 3 && args[0] == "run" && args[1] == "--client":
		err = service.Run(version, args[2])
	case len(args) == 3 && args[0] == "install" && args[1] == "--client":
		err = service.Install(args[2])
	case len(args) == 1 && args[0] == "uninstall":
		err = service.Uninstall()
	case len(args) == 1 && args[0] == "version":
		fmt.Println(version)
	default:
		fmt.Fprintln(os.Stderr, "usage: duo-service install --client <path to DUO.exe> | uninstall | version")
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "duo-service:", err)
		os.Exit(1)
	}
}
